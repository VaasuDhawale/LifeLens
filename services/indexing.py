import asyncio
import hashlib
import mimetypes
import os
import re
import stat
import zipfile
from dataclasses import dataclass, field
from enum import Enum
from pathlib import Path
from threading import Lock
from typing import Iterable
from xml.etree import ElementTree

from models.indexing import IndexPathRequest, IndexingState, IndexingStatusResponse
from services.image_embedding import CLIPImageEmbeddingService, ImageEmbeddingError
from services.multilingual import (
    UNICODE_WORD_PATTERN,
    get_language_metadata,
    normalize_unicode,
    tokenize_unicode_keywords,
)
from services.ocr import OCRExtractionError, OCRService
from services.text_embedding import SentenceBERTTextEmbeddingService, TextEmbeddingError
from services.vector_db import FAISSVectorDB, FileEmbedding, VectorDBError, file_path_key


class FileIndexingError(RuntimeError):
    """Raised when a file cannot be indexed."""


class SupportedFileType(str, Enum):
    DOCX = "docx"
    IMAGE = "image"
    TEXT = "text"
    PDF = "pdf"


@dataclass(frozen=True)
class FileIndexingConfig:
    """Configuration for local file indexing."""

    index_dir: Path = Path("database/faiss")
    scan_directories: tuple[Path, ...] = field(
        default_factory=lambda: (
            Path.home() / "Downloads",
            Path.home() / "Desktop",
        )
    )
    recursive: bool = True
    max_text_chars: int = 8_000
    max_file_bytes: int = 50 * 1024 * 1024
    max_extracted_chars: int = 500_000
    chunk_chars: int = 850
    chunk_overlap_chars: int = 150
    enable_ocr: bool = True

    def __post_init__(self) -> None:
        if min(self.max_file_bytes, self.max_extracted_chars, self.max_text_chars, self.chunk_chars) < 1:
            raise ValueError("File, extraction, and chunk limits must be positive.")
        if self.chunk_overlap_chars < 0:
            raise ValueError("Chunk overlap must be nonnegative.")


@dataclass(frozen=True)
class IndexedFileResult:
    path: Path
    file_type: SupportedFileType | None
    indexed: bool
    vector_id: int | None = None
    error: str | None = None
    unchanged: bool = False


@dataclass(frozen=True)
class IndexingSummary:
    scanned_files: int
    indexed_files: int
    skipped_files: int
    failed_files: int
    results: list[IndexedFileResult]


IMAGE_EXTENSIONS = {
    ".bmp",
    ".gif",
    ".jpeg",
    ".jpg",
    ".png",
    ".tif",
    ".tiff",
    ".webp",
}

TEXT_EXTENSIONS = {
    ".csv",
    ".htm",
    ".html",
    ".json",
    ".log",
    ".md",
    ".py",
    ".rtf",
    ".text",
    ".tsv",
    ".txt",
    ".xml",
    ".yaml",
    ".yml",
}

PDF_EXTENSIONS = {".pdf"}
DOCX_EXTENSIONS = {".docx"}
WORD_PATTERN = UNICODE_WORD_PATTERN


class FileIndexingService:
    """Scans local folders, embeds supported files, and stores vectors in FAISS."""

    def __init__(
        self,
        config: FileIndexingConfig | None = None,
        image_embedding_service: CLIPImageEmbeddingService | None = None,
        text_embedding_service: SentenceBERTTextEmbeddingService | None = None,
        ocr_service: OCRService | None = None,
        image_vector_db: FAISSVectorDB | None = None,
        text_vector_db: FAISSVectorDB | None = None,
    ) -> None:
        self.config = config or FileIndexingConfig()
        self.image_embedding_service = image_embedding_service or CLIPImageEmbeddingService()
        self.text_embedding_service = text_embedding_service or SentenceBERTTextEmbeddingService()
        self.ocr_service = ocr_service or OCRService()
        self.image_vector_db = image_vector_db or FAISSVectorDB(
            index_dir=self.config.index_dir / "images"
        )
        self.text_vector_db = text_vector_db or FAISSVectorDB(
            index_dir=self.config.index_dir / "text"
        )

        self._state = IndexingState.IDLE
        self._active_batches = 0
        self._pending_files = 0
        self._lock = Lock()
        self._mutation_lock = Lock()

    def get_status(self) -> IndexingStatusResponse:
        """Return current indexing status for API routes or diagnostics."""
        with self._lock:
            return IndexingStatusResponse(
                state=self._state,
                indexed_files=self._count_persisted_indexed_files(),
                pending_files=self._pending_files,
                index_location=self.config.index_dir,
            )

    def index_default_folders(self) -> IndexingSummary:
        """Scan and index the configured default folders, usually Downloads/Desktop."""
        return self.index_directories(
            self.config.scan_directories,
            recursive=self.config.recursive,
        )

    async def index_default_folders_async(self) -> IndexingSummary:
        """Async-friendly default folder indexing wrapper."""
        return await asyncio.to_thread(self.index_default_folders)

    def index_path(self, path: str | Path, recursive: bool | None = None) -> IndexingSummary:
        """Index one file or one folder."""
        target = Path(path).expanduser()
        if is_link_or_reparse_point(target):
            raise FileNotFoundError("The indexing path is linked or unavailable.")
        if target.is_file():
            return self._index_files([target])
        if target.is_dir():
            return self.index_directories(
                [target],
                recursive=self.config.recursive if recursive is None else recursive,
            )
        raise FileNotFoundError(f"Path does not exist: {target}")

    async def index_path_async(
        self,
        path: str | Path,
        recursive: bool | None = None,
    ) -> IndexingSummary:
        """Async-friendly path indexing wrapper."""
        return await asyncio.to_thread(self.index_path, path, recursive)

    async def queue_path(self, request: IndexPathRequest) -> None:
        """Compatibility method for the existing indexing route."""
        await self.index_path_async(request.path, recursive=request.recursive)

    def index_directories(
        self,
        directories: Iterable[str | Path],
        recursive: bool = True,
    ) -> IndexingSummary:
        """Scan folders and index every supported file discovered."""
        files: list[Path] = []
        for directory in directories:
            folder = Path(directory).expanduser()
            if is_link_or_reparse_point(folder) or not folder.is_dir():
                continue
            files.extend(self._scan_directory(folder, recursive=recursive))

        return self._index_files(files)

    def index_file(self, path: str | Path) -> IndexedFileResult:
        """Index new file bytes and retain persisted embeddings for unchanged files."""
        file_path = Path(path).expanduser()
        file_type = detect_file_type(file_path)
        if file_type is None:
            return IndexedFileResult(file_path, None, indexed=False, error="Unsupported file type.")

        try:
            if is_link_or_reparse_point(file_path) or not file_path.is_file():
                raise FileIndexingError("Linked or inaccessible files cannot be indexed.")
            file_path = file_path.resolve(strict=True)
            with self._mutation_lock:
                return self._index_file_locked(file_path, file_type)
        except (
            FileIndexingError, ImageEmbeddingError, OCRExtractionError, TextEmbeddingError,
            VectorDBError, OSError, ValueError,
        ) as exc:
            return IndexedFileResult(file_path, file_type, indexed=False, error=str(exc))

    def _index_file_locked(self, file_path: Path, file_type: SupportedFileType) -> IndexedFileResult:
        is_image = file_type == SupportedFileType.IMAGE
        primary_db = self.image_vector_db if is_image else self.text_vector_db
        primary_db.reload()
        digest, fingerprint = self._file_digest(file_path)
        existing = primary_db.file_metadata(file_path)
        profile = {
            "version": 1,
            "chunk_chars": self.config.chunk_chars,
            "chunk_overlap_chars": self.config.chunk_overlap_chars,
            "text_max_chars": self.config.max_text_chars,
            "extraction_limit": self.config.max_extracted_chars,
            "ocr": self.config.enable_ocr,
            "ocr_language": self.ocr_service.config.language if self.config.enable_ocr else None,
        }
        if existing and all(
            record["metadata"].get("sha256") == digest and record["metadata"].get("index_profile") == profile
            for record in existing
        ):
            return IndexedFileResult(file_path, file_type, indexed=False, vector_id=existing[0]["id"], unchanged=True)

        common = {
            "suffix": file_path.suffix.lower(),
            "source": "local_file_indexer",
            "sha256": digest,
            "file_size": fingerprint[0],
            "index_profile": profile,
        }
        text_embeddings = self._cached_embeddings(
            self.text_vector_db, digest, file_type, profile, common,
        )
        visual_embeddings = []
        ocr_retry = False
        if is_image:
            visual_embeddings = self._cached_embeddings(primary_db, digest, file_type, profile, common)
            needs_ocr = not visual_embeddings or bool(visual_embeddings[0].metadata.get("ocr_pending"))
            if not visual_embeddings:
                visual_embeddings = [
                    FileEmbedding(
                        self.image_embedding_service.embed_image(file_path),
                        file_type.value,
                        {**common, "content_source": "clip_image"},
                    )
                ]
            if self.config.enable_ocr and not text_embeddings and needs_ocr:
                try:
                    text = self.ocr_service.extract_text_from_image(file_path)
                    text_embeddings = self._text_embeddings(file_type, text, "ocr", common)
                except (OCRExtractionError, TextEmbeddingError):
                    ocr_retry = True
            visual_embeddings[0].metadata.pop("ocr_pending", None)
            if ocr_retry:
                visual_embeddings[0].metadata["ocr_pending"] = True
        elif not text_embeddings:
            text = self._extract_text(file_path, file_type)
            text_embeddings = self._text_embeddings(file_type, text, "text_extraction", common)

        if self._fingerprint(file_path) != fingerprint:
            raise FileIndexingError("File changed while it was being indexed. Retry after saving completes.")

        if is_image:
            if text_embeddings:
                self.text_vector_db.replace_file(file_path, text_embeddings)
            else:
                self.text_vector_db.remove_file(file_path)
            ids = self.image_vector_db.replace_file(file_path, visual_embeddings)
        else:
            ids = self.text_vector_db.replace_file(file_path, text_embeddings)
        return IndexedFileResult(file_path, file_type, indexed=True, vector_id=ids[0])

    @staticmethod
    def _cached_embeddings(
        database: FAISSVectorDB,
        digest: str,
        file_type: SupportedFileType,
        profile: dict,
        common: dict,
    ) -> list[FileEmbedding]:
        return [
            FileEmbedding(item.vector, item.file_type, {**item.metadata, **common})
            for item in database.reusable_embeddings(digest, file_type.value, profile)
        ]

    def remove_path(self, path: str | Path) -> bool:
        """Remove indexed records while retaining any original file on disk."""
        file_path = Path(path).expanduser()
        with self._mutation_lock:
            text_removed = self.text_vector_db.remove_file(file_path)
            image_removed = self.image_vector_db.remove_file(file_path)
        return text_removed or image_removed

    def _index_files(self, files: list[Path]) -> IndexingSummary:
        with self._lock:
            self._active_batches += 1
            self._state = IndexingState.RUNNING
            self._pending_files += len(files)

        results: list[IndexedFileResult] = []
        failed = False
        try:
            for file_path in files:
                results.append(self.index_file(file_path))
                with self._lock:
                    self._pending_files -= 1
        except Exception:
            failed = True
            raise
        finally:
            with self._lock:
                self._pending_files -= len(files) - len(results)
                self._active_batches -= 1
                if self._active_batches == 0:
                    self._state = IndexingState.ERROR if failed else IndexingState.IDLE

        return IndexingSummary(
            scanned_files=len(files),
            indexed_files=sum(result.indexed for result in results),
            skipped_files=sum(result.unchanged or result.file_type is None for result in results),
            failed_files=sum(
                not result.indexed and not result.unchanged and result.file_type is not None
                for result in results
            ),
            results=results,
        )

    @staticmethod
    def _fingerprint(path: Path) -> tuple[int, int, int]:
        info = path.stat()
        return info.st_size, info.st_mtime_ns, info.st_ino

    def _file_digest(self, path: Path) -> tuple[str, tuple[int, int, int]]:
        fingerprint = self._fingerprint(path)
        if fingerprint[0] > self.config.max_file_bytes:
            raise FileIndexingError("File exceeds the indexing size limit.")

        digest = hashlib.sha256()
        bytes_read = 0
        with path.open("rb") as source:
            while data := source.read(1024 * 1024):
                bytes_read += len(data)
                if bytes_read > self.config.max_file_bytes:
                    raise FileIndexingError("File exceeds the indexing size limit.")
                digest.update(data)
        if bytes_read != fingerprint[0] or self._fingerprint(path) != fingerprint:
            raise FileIndexingError("File changed while it was being read.")
        return digest.hexdigest(), fingerprint

    def _text_embeddings(
        self, file_type: SupportedFileType, text: str, source: str, common: dict,
    ) -> list[FileEmbedding]:
        full_text = normalize_extracted_text(text)[:self.config.max_extracted_chars]
        if not full_text:
            return []
        max_chunk = min(self.config.chunk_chars, self.config.max_text_chars, self.text_embedding_service.config.max_chars)
        chunks = split_text_chunks(full_text, max_chunk, self.config.chunk_overlap_chars)
        vectors = self.text_embedding_service.embed_texts(chunks)
        if len(vectors) != len(chunks):
            raise TextEmbeddingError("The configured text model returned an incomplete embedding batch.")

        script_metadata = get_language_metadata(full_text)
        return [
            FileEmbedding(
                vector,
                file_type.value,
                {
                    **common,
                    **script_metadata,
                    "content_source": source,
                    "content_char_count": len(full_text),
                    "chunk_number": ordinal,
                    "chunk_text": chunk,
                    **({"searchable_text": full_text} if ordinal == 0 else {}),
                },
            )
            for ordinal, (vector, chunk) in enumerate(zip(vectors, chunks))
        ]

    @staticmethod
    def _scan_directory(directory: Path, recursive: bool) -> list[Path]:
        if not recursive:
            return sorted(path for path in directory.iterdir() if not is_link_or_reparse_point(path) and path.is_file())

        files: list[Path] = []
        for root, directories, filenames in os.walk(directory, followlinks=False):
            folder = Path(root)
            directories[:] = [name for name in directories if not is_link_or_reparse_point(folder / name)]
            for filename in filenames:
                path = folder / filename
                if not is_link_or_reparse_point(path):
                    files.append(path)
        return sorted(files)

    def _extract_text(self, path: Path, file_type: SupportedFileType) -> str:
        if file_type == SupportedFileType.PDF:
            pages = extract_pdf_pages(path)
            if self.config.enable_ocr:
                missing = [index for index, page in enumerate(pages) if not page.strip()]
                if missing:
                    try:
                        for index, text in self.ocr_service.extract_pdf_pages(path, missing).items():
                            pages[index] = text
                    except OCRExtractionError:
                        if not any(page.strip() for page in pages):
                            raise
            text = "\n".join(pages)
        elif file_type == SupportedFileType.DOCX:
            text = extract_docx_text(path)
        else:
            text = extract_plain_text(path)

        text = normalize_extracted_text(text)
        if not text:
            raise FileIndexingError("No extractable text found in file.")
        return text

    def _count_persisted_indexed_files(self) -> int:
        paths: set[str] = set()
        for vector_db in (self.image_vector_db, self.text_vector_db):
            try:
                vector_db.reload()
                paths.update(file_path_key(record["file_path"]) for record in vector_db.list_metadata())
            except VectorDBError:
                continue
        return len(paths)


def is_link_or_reparse_point(path: Path) -> bool:
    try:
        info = path.lstat()
    except OSError:
        return True
    return stat.S_ISLNK(info.st_mode) or bool(
        getattr(info, "st_file_attributes", 0) & stat.FILE_ATTRIBUTE_REPARSE_POINT
    )


def split_text_chunks(text: str, limit: int, overlap: int) -> list[str]:
    """Keep ordered passages with bounded overlap and prefer word boundaries."""
    overlap = min(overlap, limit // 4)
    chunks = []
    start = 0
    while start < len(text):
        end = min(start + limit, len(text))
        if end < len(text):
            boundary = max(text.rfind("\n", start + limit // 2, end), text.rfind(" ", start + limit // 2, end))
            if boundary > start:
                end = boundary
        chunks.append(text[start:end].strip())
        if end == len(text):
            break
        start = end - overlap
    return [chunk for chunk in chunks if chunk]

def detect_file_type(path: str | Path) -> SupportedFileType | None:
    """Detect whether a file should be indexed as image, text, or PDF."""
    file_path = Path(path)
    suffix = file_path.suffix.lower()

    if suffix in IMAGE_EXTENSIONS:
        return SupportedFileType.IMAGE
    if suffix in PDF_EXTENSIONS:
        return SupportedFileType.PDF
    if suffix in DOCX_EXTENSIONS:
        return SupportedFileType.DOCX
    if suffix in TEXT_EXTENSIONS:
        return SupportedFileType.TEXT

    mime_type, _ = mimetypes.guess_type(file_path.name)
    if mime_type is None:
        return None
    if mime_type.startswith("image/"):
        return SupportedFileType.IMAGE
    if mime_type == "application/pdf":
        return SupportedFileType.PDF
    if mime_type == "application/vnd.openxmlformats-officedocument.wordprocessingml.document":
        return SupportedFileType.DOCX
    if mime_type.startswith("text/"):
        return SupportedFileType.TEXT

    return None


def extract_plain_text(path: str | Path) -> str:
    """Read a plain-text-like file using common local encodings."""
    file_path = Path(path)
    with file_path.open("rb") as handle:
        header = handle.read(4)
    if header.startswith((b"\xff\xfe", b"\xfe\xff")):
        return file_path.read_text(encoding="utf-16")
    for encoding in ("utf-8-sig", "cp1252", "latin-1"):
        try:
            return file_path.read_text(encoding=encoding)
        except UnicodeDecodeError:
            continue
    raise FileIndexingError(f"Unable to decode text file: {file_path}")


def extract_pdf_text(path: str | Path) -> str:
    """Extract stored text from a PDF without invoking OCR."""
    return "\n".join(extract_pdf_pages(path))


def extract_pdf_pages(path: str | Path) -> list[str]:
    """Extract bounded per-page text so OCR can target pages without a text layer."""
    from pypdf import PdfReader

    try:
        with Path(path).open("rb") as source:
            reader = PdfReader(source)
            if len(reader.pages) > 1_000:
                raise FileIndexingError("PDF exceeds the 1,000 page indexing limit.")
            return [page.extract_text() or "" for page in reader.pages]
    except FileIndexingError:
        raise
    except Exception as exc:
        raise FileIndexingError("Unable to extract text from the PDF.") from exc

def extract_docx_text(path: str | Path) -> str:
    """Extract full text from a DOCX file without external dependencies."""
    file_path = Path(path)
    xml_names = (
        "word/document.xml",
        "word/footnotes.xml",
        "word/endnotes.xml",
        "word/comments.xml",
    )

    try:
        with zipfile.ZipFile(file_path) as archive:
            members = archive.infolist()
            if len(members) > 2_000:
                raise FileIndexingError("DOCX contains too many archive entries.")
            documents = [
                member for member in members
                if member.filename in xml_names
                or (
                    member.filename.startswith(("word/header", "word/footer"))
                    and member.filename.endswith(".xml")
                )
            ]
            if not any(member.filename == "word/document.xml" for member in documents):
                raise FileIndexingError("DOCX does not contain a Word document.")
            if sum(member.file_size for member in documents) > 16 * 1024 * 1024:
                raise FileIndexingError("DOCX text exceeds the extraction limit.")

            text_parts = []
            for member in documents:
                with archive.open(member) as part:
                    data = part.read(16 * 1024 * 1024 + 1)
                if len(data) > 16 * 1024 * 1024 or b"<!DOCTYPE" in data.upper() or b"<!ENTITY" in data.upper():
                    raise FileIndexingError("DOCX contains an unsupported XML declaration or oversized part.")
                text_parts.append(extract_docx_xml_text(data))
    except (OSError, zipfile.BadZipFile, ElementTree.ParseError) as exc:
        raise FileIndexingError(f"Unable to extract text from DOCX: {file_path}") from exc

    return "\n".join(part for part in text_parts if part.strip())


def extract_docx_xml_text(xml_bytes: bytes) -> str:
    """Extract text from one WordprocessingML XML part."""
    root = ElementTree.fromstring(xml_bytes)
    namespace = {"w": "http://schemas.openxmlformats.org/wordprocessingml/2006/main"}
    paragraphs: list[str] = []

    for paragraph in root.findall(".//w:p", namespace):
        fragments: list[str] = []
        for element in paragraph.iter():
            if element.tag == f"{{{namespace['w']}}}t" and element.text:
                fragments.append(element.text)
            elif element.tag == f"{{{namespace['w']}}}tab":
                fragments.append("\t")
            elif element.tag == f"{{{namespace['w']}}}br":
                fragments.append("\n")
        paragraph_text = "".join(fragments).strip()
        if paragraph_text:
            paragraphs.append(paragraph_text)

    if paragraphs:
        return "\n".join(paragraphs)

    return "\n".join(
        element.text or ""
        for element in root.iter(f"{{{namespace['w']}}}t")
        if element.text
    )


def normalize_extracted_text(text: str) -> str:
    """Normalize extracted content while preserving full searchable text and Unicode NFC."""
    text = normalize_unicode(text)
    lines = [re.sub(r"[ \t]+", " ", line).strip() for line in text.splitlines()]
    compacted_lines: list[str] = []
    previous_blank = False
    for line in lines:
        if not line:
            if not previous_blank:
                compacted_lines.append("")
            previous_blank = True
            continue
        compacted_lines.append(line)
        previous_blank = False
    return "\n".join(compacted_lines).strip()


def tokenize_keywords(text: str) -> list[str]:
    """Extract normalized keyword tokens for exact-match ranking metadata."""
    return tokenize_unicode_keywords(text)
