import asyncio
from collections import Counter
from dataclasses import dataclass, field
from pathlib import Path
from typing import Iterable

import regex

from models.search import SearchMode, SearchRequest, SearchResponse, SearchResult
from services.image_embedding import CLIPImageEmbeddingService, ImageEmbeddingError
from services.multilingual import (
    UNSPACED_SCRIPT,
    WORD_CHARACTER,
    normalize_unicode,
    tokenize_unicode_keywords,
)
from services.text_embedding import SentenceBERTTextEmbeddingService, TextEmbeddingError
from services.vector_db import FAISSVectorDB, VectorDBError, file_path_key


DOCUMENT_FILE_TYPES = {"text", "pdf", "docx", "document"}
VISUAL_TEXT_SIMILARITY_THRESHOLD = 0.25
VISUAL_RELEVANCE_SCALE = 0.45 / VISUAL_TEXT_SIMILARITY_THRESHOLD
TEXT_SIMILARITY_FLOOR = 0.25
VISUAL_SIMILARITY_FLOOR = 0.15
RRF_RANK_OFFSET = 20
RETRIEVAL_ERRORS = (TextEmbeddingError, ImageEmbeddingError, VectorDBError)


@dataclass
class RankedCandidate:
    path: str
    file_name: str
    file_type: str
    metadata: dict
    keyword_score: float = 0.0
    semantic_similarity: float = 0.0
    visual_similarity: float = 0.0
    occurrence_count: int = 0
    snippet: str | None = None
    matched_keywords: set[str] = field(default_factory=set)
    filename_match: bool = False
    content_match: bool = False
    ranks: dict[str, int] = field(default_factory=dict)
    vector_ids: set[int] = field(default_factory=set)


@dataclass(frozen=True)
class KeywordEvidence:
    score: float
    occurrence_count: int
    matched_keywords: set[str]
    filename_match: bool
    content_match: bool
    snippet: str | None


class SearchService:
    """Retrieve local files using literal, lexical, document, and visual evidence."""

    def __init__(
        self,
        text_embedding_service: SentenceBERTTextEmbeddingService,
        image_embedding_service: CLIPImageEmbeddingService,
        text_vector_db: FAISSVectorDB,
        image_vector_db: FAISSVectorDB,
    ) -> None:
        self.text_embedding_service = text_embedding_service
        self.image_embedding_service = image_embedding_service
        self.text_vector_db = text_vector_db
        self.image_vector_db = image_vector_db

    async def search(self, request: SearchRequest) -> SearchResponse:
        query = normalize_unicode(request.query.strip())
        if not query:
            return SearchResponse(query=query, results=[], count=0)

        requested_types = {file_type.lower() for file_type in request.file_types}
        candidates: dict[str, RankedCandidate] = {}
        warnings: list[str] = []
        if request.mode != SearchMode.SEMANTIC:
            candidates, warnings = await asyncio.to_thread(
                self._keyword_candidates, query, requested_types, request.mode
            )

        if request.mode in {SearchMode.HYBRID, SearchMode.SEMANTIC}:
            pool_size = min(max(request.limit * 4, 30), 200)
            tasks = []
            if not requested_types or requested_types - {"video", "other"}:
                tasks.append(("text", self._search_text(query, pool_size, requested_types)))
            if not requested_types or "image" in requested_types:
                tasks.append(("image", self._search_images(query, pool_size)))

            results = await asyncio.gather(*(task for _, task in tasks), return_exceptions=True)
            for (source, _), matches in zip(tasks, results):
                if isinstance(matches, RETRIEVAL_ERRORS):
                    warning = "Document semantic search is unavailable." if source == "text" else "Visual search is unavailable."
                    warnings.append(warning)
                elif isinstance(matches, BaseException):
                    raise matches
                else:
                    self._add_vector_candidates(candidates, source, matches)

        results = self._rank_results(candidates.values(), request.mode, request.threshold, request.limit)
        return SearchResponse(query=query, results=results, count=len(results), warnings=list(dict.fromkeys(warnings)))

    async def _search_text(self, query: str, limit: int, requested_types: set[str]) -> list[dict]:
        await asyncio.to_thread(self.text_vector_db.reload)
        if self.text_vector_db.total_vectors == 0:
            return []

        filters = set(requested_types)
        if "document" in filters:
            filters.update(DOCUMENT_FILE_TYPES)
        query_vector = await self.text_embedding_service.embed_text_async(query)
        return await asyncio.to_thread(
            self.text_vector_db.search_vector,
            query_vector,
            limit,
            filters or None,
            unique_files=True,
        )

    async def _search_images(self, query: str, limit: int) -> list[dict]:
        await asyncio.to_thread(self.image_vector_db.reload)
        if self.image_vector_db.total_vectors == 0:
            return []
        query_vector = await self.image_embedding_service.embed_text_async(query)
        return await self._search_image_vectors(query_vector, limit)

    async def _search_image_vectors(self, query_vector: list[float], limit: int) -> list[dict]:
        return await asyncio.to_thread(
            self.image_vector_db.search_vector,
            query_vector,
            limit,
            "image",
            unique_files=True,
        )

    async def search_visual_text(self, query: str, limit: int, threshold: float) -> SearchResponse:
        query = normalize_unicode(query.strip())
        if not query:
            raise ValueError("Enter a description to search image content.")
        return self._visual_response(query, await self._search_images(query, limit), threshold)

    async def search_visual_image(self, path: Path, limit: int, threshold: float) -> SearchResponse:
        await asyncio.to_thread(self.image_vector_db.reload)
        query_vector = await self.image_embedding_service.embed_image_async(path)
        matches = await self._search_image_vectors(query_vector, limit)
        return self._visual_response("Similar images", matches, threshold)

    @staticmethod
    def _visual_response(query: str, matches: list[dict], threshold: float) -> SearchResponse:
        results = [
            SearchResult(
                path=Path(match["file_path"]),
                title=match["file_name"],
                score=clamp_score(match["score"]),
                metadata={"file_type": "image", "visual_similarity": match["score"]},
            )
            for match in matches
            if match["score"] >= threshold
        ]
        return SearchResponse(query=query, results=results, count=len(results))

    def _keyword_candidates(
        self, query: str, requested_types: set[str], mode: SearchMode,
    ) -> tuple[dict[str, RankedCandidate], list[str]]:
        candidates: dict[str, RankedCandidate] = {}
        query_terms = set(tokenize_unicode_keywords(query))
        if not query_terms and mode != SearchMode.EXACT:
            return candidates, []

        literal = literal_pattern(query)
        warnings: list[str] = []
        stores = [("Document", self.text_vector_db)]
        if not requested_types or "image" in requested_types:
            stores.append(("Image", self.image_vector_db))

        for label, database in stores:
            try:
                database.reload()
            except VectorDBError:
                warnings.append(f"{label} index is unavailable.")
                continue
            for record in database.list_metadata():
                file_type = str(record["file_type"])
                if not is_requested_type(file_type, requested_types):
                    continue
                metadata = record.get("metadata", {})
                if metadata.get("chunk_number", 0):
                    continue
                evidence = keyword_evidence(literal, query_terms, str(record["file_name"]), metadata, mode)
                if evidence.score <= 0:
                    continue

                key = file_path_key(record["file_path"])
                if key not in candidates:
                    candidates[key] = candidate_from_record(record)
                candidate = candidates[key]
                if evidence.score > candidate.keyword_score:
                    candidate.snippet = evidence.snippet
                candidate.keyword_score = max(candidate.keyword_score, evidence.score)
                candidate.occurrence_count = max(candidate.occurrence_count, evidence.occurrence_count)
                candidate.matched_keywords.update(evidence.matched_keywords)
                candidate.filename_match |= evidence.filename_match
                candidate.content_match |= evidence.content_match

        ordered = sorted(
            candidates.values(),
            key=lambda item: (-item.keyword_score, -item.occurrence_count, item.file_name.casefold()),
        )
        for rank, candidate in enumerate(ordered, start=1):
            candidate.ranks["keyword"] = rank
        return candidates, warnings

    @staticmethod
    def _add_vector_candidates(candidates: dict[str, RankedCandidate], source: str, matches: list[dict]) -> None:
        floor = VISUAL_SIMILARITY_FLOOR if source == "image" else TEXT_SIMILARITY_FLOOR
        rank = 0
        for match in matches:
            similarity = clamp_score(match["score"])
            if similarity < floor:
                continue

            key = file_path_key(match["file_path"])
            if key not in candidates:
                candidates[key] = candidate_from_record(match)
            candidate = candidates[key]
            if source in candidate.ranks:
                continue
            rank += 1
            candidate.ranks[source] = rank
            candidate.vector_ids.add(match["id"])
            if source == "image":
                candidate.visual_similarity = similarity
            else:
                candidate.semantic_similarity = similarity
                if candidate.snippet is None:
                    metadata = match.get("metadata", {})
                    candidate.snippet = preview_text(str(metadata.get("chunk_text") or extract_searchable_text(metadata)))

    @staticmethod
    def _rank_results(
        candidates: Iterable[RankedCandidate], mode: SearchMode, threshold: float, limit: int
    ) -> list[SearchResult]:
        ranked = []
        for candidate in candidates:
            visual_strength = clamp_score(candidate.visual_similarity * VISUAL_RELEVANCE_SCALE)
            score = max(candidate.keyword_score, candidate.semantic_similarity, visual_strength)
            if not score or score < threshold:
                continue
            if mode in {SearchMode.HYBRID, SearchMode.SEMANTIC}:
                ranking_score = sum(
                    (1.2 if source == "keyword" else 1.0) / (RRF_RANK_OFFSET + rank)
                    for source, rank in candidate.ranks.items()
                )
            else:
                ranking_score = score

            explanation = {
                "matched_keywords": sorted(candidate.matched_keywords),
                "filename_match": candidate.filename_match,
                "content_match": candidate.content_match,
                "keyword_score": round(candidate.keyword_score, 4),
                "semantic_similarity": round(candidate.semantic_similarity, 4),
                "final_score": round(score, 4),
                "occurrence_count": candidate.occurrence_count,
                "search_mode": mode.value,
            }
            if "image" in candidate.ranks:
                explanation["visual_similarity"] = round(candidate.visual_similarity, 4)
            metadata = {
                key: candidate.metadata[key]
                for key in ("content_source", "primary_script", "scripts", "is_multilingual", "language", "languages")
                if key in candidate.metadata
            }
            metadata.update(
                explanation,
                file_type=candidate.file_type,
                match_sources=sorted(candidate.ranks),
                match_explanation=explanation,
                vector_ids=sorted(candidate.vector_ids),
                search_backend="hybrid" if len(candidate.ranks) > 1 else next(iter(candidate.ranks)),
            )
            result = SearchResult(
                path=Path(candidate.path),
                title=candidate.file_name,
                snippet=candidate.snippet,
                score=score,
                metadata=metadata,
            )
            ranked.append((ranking_score, candidate.occurrence_count, candidate.file_name.casefold(), result))

        ranked.sort(key=lambda item: (-item[0], -item[1], item[2]))
        return [item[3] for item in ranked[:limit]]


def candidate_from_record(record: dict) -> RankedCandidate:
    return RankedCandidate(
        path=str(record["file_path"]),
        file_name=str(record["file_name"]),
        file_type=str(record["file_type"]),
        metadata=dict(record.get("metadata", {})),
    )


def is_requested_type(file_type: str, requested_types: set[str]) -> bool:
    return (
        not requested_types
        or file_type in requested_types
        or ("document" in requested_types and file_type in DOCUMENT_FILE_TYPES)
        or ("other" in requested_types and file_type not in DOCUMENT_FILE_TYPES | {"image", "video"})
    )


def literal_pattern(text: str) -> regex.Pattern:
    """Match a contiguous NFC phrase with whole-word edges in spaced scripts."""
    literal = r"\s+".join(regex.escape(part) for part in regex.split(r"\s+", text))
    left_edge = regex.fullmatch(WORD_CHARACTER, text[0]) and not regex.fullmatch(UNSPACED_SCRIPT, text[0])
    right_edge = regex.fullmatch(WORD_CHARACTER, text[-1]) and not regex.fullmatch(UNSPACED_SCRIPT, text[-1])
    if left_edge:
        literal = rf"(?<!{WORD_CHARACTER}){literal}"
    if right_edge:
        literal = rf"{literal}(?!{WORD_CHARACTER})"
    return regex.compile(literal, regex.IGNORECASE | regex.FULLCASE)


def keyword_evidence(
    literal: regex.Pattern, query_terms: set[str], name: str, metadata: dict, mode: SearchMode,
) -> KeywordEvidence:
    filename = normalize_unicode(name)
    content = normalize_unicode(extract_searchable_text(metadata))
    filename_hits = list(literal.finditer(filename))
    content_hits = list(literal.finditer(content))
    if mode == SearchMode.EXACT:
        return KeywordEvidence(
            score=float(bool(filename_hits or content_hits)),
            occurrence_count=len(filename_hits) + len(content_hits),
            matched_keywords=query_terms if filename_hits or content_hits else set(),
            filename_match=bool(filename_hits),
            content_match=bool(content_hits),
            snippet=preview_text(content, content_hits[0].start()) if content_hits else None,
        )

    filename_counts = Counter(tokenize_unicode_keywords(filename))
    content_counts = Counter(tokenize_unicode_keywords(content))
    for term in query_terms:
        if len(term) == 1 and regex.fullmatch(UNSPACED_SCRIPT, term):
            term_pattern = literal_pattern(term)
            filename_counts[term] = len(term_pattern.findall(filename))
            content_counts[term] = len(term_pattern.findall(content))
    if not content:
        content_counts.update(tokenize_unicode_keywords(" ".join(str(term) for term in metadata.get("content_terms") or [])))

    filename_terms = {term for term in query_terms if filename_counts[term] > 0}
    content_terms = {term for term in query_terms if content_counts[term] > 0}
    matched = filename_terms | content_terms
    if not matched:
        return KeywordEvidence(0.0, 0, set(), False, False, None)

    count = sum(filename_counts[term] + content_counts[term] for term in matched)
    score = (
        0.75 * len(matched) / len(query_terms)
        + 0.12 * len(filename_terms) / len(query_terms)
        + 0.08 * bool(filename_hits or content_hits)
        + 0.05 * min(count / len(query_terms) / 4, 1.0)
    )
    position = content_hits[0].start() if content_hits else first_term_position(content, content_terms)
    return KeywordEvidence(score, count, matched, bool(filename_terms), bool(content_terms), preview_text(content, position))


def extract_searchable_text(metadata: dict) -> str:
    return str(
        metadata.get("searchable_text") or metadata.get("chunk_text")
        or metadata.get("ocr_text") or metadata.get("text_preview") or ""
    )


def first_term_position(text: str, terms: set[str]) -> int | None:
    matches = (literal_pattern(term).search(text) for term in terms)
    return min((match.start() for match in matches if match is not None), default=None)


def preview_text(text: str, position: int | None = None) -> str | None:
    start = max(0, (position or 0) - 85)
    end = min(len(text), start + 220)
    excerpt = text[start:end].strip()
    if not excerpt:
        return None
    return f"{'…' if start else ''}{excerpt}{'…' if end < len(text) else ''}"


def clamp_score(score: float) -> float:
    return min(1.0, max(0.0, float(score)))
