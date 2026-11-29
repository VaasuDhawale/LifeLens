import asyncio
import json
from pathlib import Path
from types import SimpleNamespace

import faiss
import numpy as np
import pytest

from models.search import SearchMode, SearchRequest
from services.indexing import FileIndexingConfig, FileIndexingService
from services.multilingual import get_language_metadata
from services.search_service import SearchService
from services.vector_db import FAISSVectorDB, VectorDBError


class TextEncoder:
    def __init__(self):
        self.config = SimpleNamespace(max_chars=8_000)
        self.batches = []

    async def embed_text_async(self, query):
        return [1.0, 0.0]

    def embed_texts(self, chunks):
        self.batches.append(chunks)
        return [[1.0, 0.0] for chunk in chunks]


def run_search(service, query, mode, threshold=0.45, file_types=None):
    request = SearchRequest(query=query, mode=mode, threshold=threshold, file_types=file_types or [])
    return asyncio.run(service.search(request)).results


def test_exact_requires_an_in_order_literal_phrase_and_word_edges(tmp_path):
    text = FAISSVectorDB(tmp_path / "text")
    images = FAISSVectorDB(tmp_path / "images")
    for name, contents in (
        ("right.txt", "Our DAX formulas cover Power\nBI, with C++ notes."),
        ("conflated.txt", "The BI section follows a unit about power."),
        ("prefix.txt", "The DAXON name appears here."),
        ("accented.txt", "École"),
    ):
        text.add_vector([1.0, 0.0], tmp_path / name, "text", metadata={"searchable_text": contents})
    text.add_vector([1.0, 0.0], tmp_path / "legacy.txt", "text", metadata={"content_terms": ["dax"]})
    service = SearchService(None, None, text, images)

    for query in ("DAX", "power BI", "C++"):
        assert [item.title for item in run_search(service, query, SearchMode.EXACT)] == ["right.txt"]
    assert [item.title for item in run_search(service, "E\u0301COLE", SearchMode.EXACT, threshold=1)] == ["accented.txt"]
    assert not run_search(service, "ecole", SearchMode.EXACT)


def test_keyword_threshold_and_multilingual_segmentation(tmp_path):
    text = FAISSVectorDB(tmp_path / "text")
    images = FAISSVectorDB(tmp_path / "images")
    for name, contents in (
        ("travel.txt", "Goa travel plans for our summer trip"),
        ("classes.txt", "A class trip with no other details"),
        ("ya.txt", "猫が東京駅近くにいます。"),
        ("mr.txt", "मुंबईच्या प्रवासाची माहिती Goa"),
        ("ar.txt", "مرحبا بالعالم"),
    ):
        text.add_vector([1.0, 0.0], tmp_path / name, "text", metadata={"searchable_text": contents})
    service = SearchService(None, None, text, images)

    assert [item.title for item in run_search(service, "Goa trip", SearchMode.KEYWORD)] == ["travel.txt"]
    assert len(run_search(service, "Goa trip", SearchMode.KEYWORD, threshold=0.2)) == 3
    assert [item.title for item in run_search(service, "東京駅", SearchMode.KEYWORD)] == ["ya.txt"]
    assert [item.title for item in run_search(service, "猫", SearchMode.KEYWORD)] == ["ya.txt"]
    assert [item.title for item in run_search(service, "मुंबईच्या", SearchMode.KEYWORD)] == ["mr.txt"]
    results = run_search(service, "مرحبا", SearchMode.KEYWORD)
    assert results[0].snippet == "مرحبا بالعالم"
    assert get_language_metadata("東京 Tokyo")["is_multilingual"] is True


def test_semantic_and_hybrid_admit_vector_only_matches_and_apply_threshold(tmp_path):
    text = FAISSVectorDB(tmp_path / "text")
    images = FAISSVectorDB(tmp_path / "images")
    text.add_vector([0.8, 0.6], tmp_path / "travel.txt", "text", metadata={"searchable_text": "A weekend in Goa."})
    text.add_vector([0.2, 0.98], tmp_path / "lectures.txt", "text", metadata={"searchable_text": "Class notes."})
    service = SearchService(TextEncoder(), None, text, images)
    for mode in (SearchMode.SEMANTIC, SearchMode.HYBRID):
        result = run_search(service, "viaje a la playa", mode, file_types=["document"])
        assert [item.title for item in result] == ["travel.txt"]
        assert result[0].snippet == "A weekend in Goa."
        assert not run_search(service, "viaje a la playa", mode, threshold=0.9)


def test_unchanged_reuses_embeddings_changed_replaces_chunks_and_restart_persists(tmp_path):
    config = FileIndexingConfig(index_dir=tmp_path / "index", enable_ocr=False, chunk_chars=85)
    encoder = TextEncoder()
    indexer = FileIndexingService(config, text_embedding_service=encoder)
    file_path = tmp_path / "माझे.txt"
    file_path.write_text("A memory worth keeping. " * 20, encoding="utf-8")

    first = indexer.index_file(file_path)
    assert first.indexed
    old_ids = {item["id"] for item in indexer.text_vector_db.list_metadata()}
    assert len(old_ids) > 1
    assert indexer.index_file(file_path).unchanged
    assert len(encoder.batches) == 1

    file_path.write_text("मुंबईच्या प्रवासाची माहिती.", encoding="utf-8")
    assert indexer.index_file(file_path).indexed
    stored = indexer.text_vector_db.list_metadata()
    assert all(item["id"] not in old_ids for item in stored)
    assert stored[0]["metadata"]["sha256"]
    assert len(encoder.batches) == 2

    reopened = FileIndexingService(config, text_embedding_service=encoder)
    assert reopened.index_file(file_path).unchanged
    assert reopened.get_status().indexed_files == 1
    assert len(encoder.batches) == 2
    assert reopened.remove_path(file_path)
    assert file_path.exists()
    assert not FAISSVectorDB(config.index_dir / "text").list_metadata()


def test_legacy_pair_is_retained_and_mismatched_model_is_rejected(tmp_path):
    index = faiss.IndexFlatIP(2)
    index.add(np.asarray([[1.0, 0.0]], dtype=np.float32))
    vector_file = tmp_path / "vectors.faiss"
    metadata_file = tmp_path / "vectors_metadata.json"
    vector_file.write_bytes(faiss.serialize_index(index).tobytes())
    metadata_file.write_text(
        json.dumps([{"file_path": "old.txt", "file_name": "old.txt", "file_type": "text", "extra": {}}]),
        encoding="utf-8",
    )
    original = (vector_file.read_bytes(), metadata_file.read_bytes())
    parameters = {"model_id": "model-one", "legacy_model_id": "model-one", "legacy_dimension": 2}
    db = FAISSVectorDB(tmp_path, **parameters)
    assert db.add_vector([0.0, 1.0], "new.txt", "text") == 1
    assert (vector_file.read_bytes(), metadata_file.read_bytes()) == original
    assert db.remove_file("old.txt")
    assert [entry["id"] for entry in FAISSVectorDB(tmp_path, **parameters).list_metadata()] == [1]
    with pytest.raises(VectorDBError, match="different embedding model"):
        FAISSVectorDB(tmp_path, model_id="model-two")


def test_failed_checkpoint_keeps_last_committed_vectors(tmp_path, monkeypatch):
    db = FAISSVectorDB(tmp_path)
    db.add_vector([1, 0], "first.txt", "text")

    def unavailable(*args):
        raise OSError("Simulated storage failure.")

    monkeypatch.setattr(db, "_persist", unavailable)
    with pytest.raises(VectorDBError, match="commit"):
        db.add_vector([0, 1], "second.txt", "text")
    assert [Path(record["file_path"]).name for record in db.list_metadata()] == ["first.txt"]
    assert FAISSVectorDB(tmp_path).total_vectors == 1

def test_identical_copy_reuses_vectors_and_preserves_independent_file_entries(tmp_path):
    config = FileIndexingConfig(index_dir=tmp_path / "index", enable_ocr=False)
    encoder = TextEncoder()
    indexer = FileIndexingService(config, text_embedding_service=encoder)
    original, copy = tmp_path / "original.txt", tmp_path / "copy.txt"
    for path in (original, copy):
        path.write_text("The same content", encoding="utf-8")
        assert indexer.index_file(path).indexed

    assert len(encoder.batches) == 1
    assert indexer.get_status().indexed_files == 2
    assert indexer.remove_path(original)
    assert indexer.get_status().indexed_files == 1
    assert indexer.text_vector_db.list_metadata()[0]["file_name"] == "copy.txt"


def test_parallel_store_instances_refresh_before_committing(tmp_path):
    first = FAISSVectorDB(tmp_path)
    second = FAISSVectorDB(tmp_path)
    first.add_vector([1, 0], "first.txt", "text")
    second.add_vector([0, 1], "second.txt", "text")
    first.reload()
    assert [record["file_name"] for record in first.list_metadata()] == ["first.txt", "second.txt"]

def test_local_language_identification_handles_languages_sharing_a_script():
    marathi = "आमच्या गावात दरवर्षी पावसाळ्यात नदी भरून वाहते. आम्ही मित्रांसोबत गोव्याला जाण्याची तयारी करत आहोत."
    hindi = "हम अपने परिवार के साथ अगले सप्ताह गोवा जाने की योजना बना रहे हैं। वहाँ समुद्र के किनारे ठहरने के लिए होटल खोज रहे हैं।"
    english = "Our family is travelling to the coast next week, and we would like to find a quiet place near the beach."
    french = "La semaine prochaine, nous allons partir en famille au bord de la mer et nous cherchons un hôtel calme près de la plage."
    assert get_language_metadata(marathi)["language"] == "mr"
    assert get_language_metadata(hindi)["language"] == "hi"
    mixed = get_language_metadata(f"{english}\n\n{french}")
    assert mixed["scripts"] == ["Latin"]
    assert mixed["languages"] == ["en", "fr"]
    assert mixed["is_multilingual"]
