from io import BytesIO
from math import sqrt
from pathlib import Path
from types import SimpleNamespace

import pytest
from fastapi.testclient import TestClient
from PIL import Image

from app.config import Settings, get_settings
from app.dependencies import get_indexing_service, get_search_service
from app.main import app
from models.search import SearchMode
from services.indexing import FileIndexingConfig, FileIndexingService
from services.search_service import SearchService
from services.vector_db import FAISSVectorDB

client = TestClient(app, base_url="http://127.0.0.1:8000", client=("127.0.0.1", 50000))

def test_health_endpoint():
    response = client.get("/api/v1/health")
    assert response.status_code == 200
    data = response.json()
    assert data["status"] == "ok"
    assert "version" in data
    assert "app_name" in data

def test_indexing_status():
    response = client.get("/api/v1/index/status")
    assert response.status_code == 200
    data = response.json()
    assert "state" in data
    assert "indexed_files" in data
    assert "index_location" in data

def test_no_duplicate_routes():
    # Without /api/v1 prefix, endpoint should return 404
    response = client.post("/search", json={"query": "test"})
    assert response.status_code == 404

def test_search_endpoint_exact():
    response = client.post(
        "/api/v1/search",
        json={"query": "document", "mode": "exact", "limit": 5, "threshold": 0.4}
    )
    assert response.status_code == 200
    data = response.json()
    assert "query" in data
    assert "results" in data
    assert isinstance(data["results"], list)

def test_search_endpoint_get():
    response = client.get("/api/v1/search?q=test&limit=5")
    assert response.status_code == 200
    data = response.json()
    assert "results" in data

def test_file_preview_requires_an_indexed_source(tmp_path):
    unindexed = tmp_path / "unindexed.txt"
    unindexed.write_text("A local file outside the library.", encoding="utf-8")
    preview = client.get("/api/v1/files/preview", params={"path": str(unindexed)})
    assert preview.status_code == 404
    assert unindexed.read_text(encoding="utf-8") not in preview.text


def test_file_preview_nonexistent(tmp_path):
    response = client.get("/api/v1/files/preview", params={"path": str(tmp_path / "missing.txt")})
    assert response.status_code == 404

def test_clusters_endpoint():
    response = client.get("/api/v1/clusters")
    assert response.status_code == 200
    data = response.json()
    assert "clusters" in data
    assert "count" in data


@pytest.fixture
def query_image_png():
    with BytesIO() as output:
        Image.new("RGB", (24, 24), "darkorange").save(output, "PNG")
        return output.getvalue()


@pytest.fixture
def visual_client(tmp_path, monkeypatch, query_image_png):
    images = FAISSVectorDB(tmp_path / "images")
    for name, similarity in (("gemini.png", 0.2635), ("gemini.png", 0.26), ("diagram.png", 0.15)):
        images.add_vector([similarity, sqrt(1 - similarity**2)], name, "image")

    class ImageEncoder:
        async def embed_text_async(self, query):
            assert query == "anime"
            return [1.0, 0.0]

        async def embed_image_async(self, path):
            assert path.read_bytes() == query_image_png
            return [1.0, 0.0]

    service = SearchService(None, ImageEncoder(), FAISSVectorDB(tmp_path / "text"), images)
    monkeypatch.setitem(app.dependency_overrides, get_search_service, lambda: service)
    return client


@pytest.mark.parametrize("mode", ["hybrid", "semantic"])
def test_main_search_finds_image_content_without_filename_match(visual_client, mode):
    response = visual_client.post("/api/v1/search", json={"query": "anime", "mode": mode})
    assert response.status_code == 200
    results = response.json()["results"]
    assert [item["title"] for item in results] == ["gemini.png"]
    assert results[0]["metadata"]["filename_match"] is False
    assert results[0]["metadata"]["visual_similarity"] == pytest.approx(0.2635)


def test_visual_search_deduplicates_results_and_keyword_search_still_matches_names(visual_client):
    visual = visual_client.get("/api/v1/search/visual", params={"q": "anime", "limit": 2, "threshold": 0})
    assert visual.status_code == 200
    assert [item["title"] for item in visual.json()["results"]] == ["gemini.png", "diagram.png"]
    keyword = visual_client.post("/api/v1/search", json={"query": "gemini", "mode": "keyword"})
    assert keyword.status_code == 200
    assert [item["title"] for item in keyword.json()["results"]] == ["gemini.png"]


def test_visual_search_accepts_an_image_query(visual_client, query_image_png):
    response = visual_client.post(
        "/api/v1/search/visual/image",
        files={"upload": ("query.png", query_image_png, "image/png")},
        params={"threshold": 0.25},
    )
    assert response.status_code == 200
    assert [item["title"] for item in response.json()["results"]] == ["gemini.png"]


@pytest.fixture
def library_client(tmp_path, monkeypatch):
    source = tmp_path / "sources"
    source.mkdir()
    settings = Settings(
        _env_file=None,
        index_dir=tmp_path / "index",
        storage_dir=tmp_path / "storage",
        max_upload_bytes=1024,
    )

    class TextEncoder:
        config = SimpleNamespace(max_chars=1000)

        @staticmethod
        def embed_texts(chunks):
            return [[1.0, 0.0] for _ in chunks]

    indexer = FileIndexingService(
        FileIndexingConfig(index_dir=settings.index_dir, scan_directories=(source,), enable_ocr=False),
        text_embedding_service=TextEncoder(),
    )
    searcher = SearchService(None, None, indexer.text_vector_db, indexer.image_vector_db)
    monkeypatch.setitem(app.dependency_overrides, get_settings, lambda: settings)
    monkeypatch.setitem(app.dependency_overrides, get_indexing_service, lambda: indexer)
    monkeypatch.setitem(app.dependency_overrides, get_search_service, lambda: searcher)
    return client, source


def test_library_upload_search_preview_download_and_index_removal(library_client):
    http, _ = library_client
    content = "DAX aggregation résumé".encode()
    response = http.post(
        "/api/v1/files/upload",
        files={"upload": ("data-notes.txt", content, "text/plain")},
        headers={"origin": "http://127.0.0.1:4173"},
    )
    assert response.status_code == 201
    file = response.json()["file"]
    assert file["size_bytes"] == len(content)
    assert file["modified_at"]
    query = {"path": file["path"]}

    listing = http.get("/api/v1/files").json()
    assert listing["count"] == 1
    assert listing["files"][0]["modified_at"]
    assert "searchable_text" not in listing["files"][0]["metadata"]
    assert http.get("/api/v1/files/metadata", params=query).json()["file_name"] == "data-notes.txt"

    search = http.get("/api/v1/search", params={"q": "DAX", "mode": "exact"}).json()
    assert search["results"][0]["title"] == "data-notes.txt"

    preview = http.get("/api/v1/files/preview", params=query)
    assert preview.content == content
    assert preview.headers["content-disposition"].startswith("inline")
    assert preview.headers["x-content-type-options"] == "nosniff"
    download = http.get("/api/v1/files/preview", params={**query, "download": True})
    assert download.content == content
    assert download.headers["content-disposition"].startswith("attachment")

    removed = http.delete("/api/v1/files", params=query)
    assert removed.status_code == 200
    assert removed.json()["source_deleted"] is False
    assert Path(file["path"]).read_bytes() == content
    assert http.get("/api/v1/files/preview", params=query).status_code == 404
    assert http.get("/api/v1/files").json()["count"] == 0


def test_indexing_path_completes_in_configured_library(library_client):
    http, root = library_client
    file = root / "notes.txt"
    file.write_text("search test", encoding="utf-8")
    result = http.post("/api/v1/index/path", json={"path": str(file)})
    assert result.status_code == 200
    assert result.json()["summary"]["indexed_files"] == 1
    assert http.get("/api/v1/index/status").json()["indexed_files"] == 1

    outside = root.parent / "outside.txt"
    outside.write_text("ordinary file", encoding="utf-8")
    assert http.post("/api/v1/index/path", json={"path": str(outside)}).status_code == 403


@pytest.mark.parametrize(("name", "content", "expected"), [
    ("photo.png", b"not an image", 422),
    ("document.xyz", b"unsupported document type", 415),
    ("oversized.txt", b"a" * 1025, 413),
])
def test_library_validates_ordinary_upload_inputs(library_client, name, content, expected):
    http, _ = library_client
    response = http.post("/api/v1/files/upload", files={"upload": (name, content)})
    assert response.status_code == expected
    assert http.get("/api/v1/files").json()["count"] == 0


def test_local_browser_origin_policy():
    local = client.get("/api/v1/health", headers={"origin": "http://127.0.0.1:5173"})
    assert local.status_code == 200
    assert local.headers["access-control-allow-origin"] == "http://127.0.0.1:5173"
    assert "access-control-allow-credentials" not in local.headers
    assert local.headers["cache-control"] == "no-store"


def test_utf16_preview_preserves_original_text(library_client):
    http, _ = library_client
    phrase = "देवनागरी résumé 日本語"
    uploaded = http.post(
        "/api/v1/files/upload",
        files={"upload": ("utf16-notes.txt", phrase.encode("utf-16"))},
    )
    assert uploaded.status_code == 201
    response = http.get("/api/v1/files/preview", params={"path": uploaded.json()["file"]["path"]})
    assert response.status_code == 200
    assert response.encoding == "utf-16"
    assert response.text == phrase


def test_cross_site_browser_mutation_is_rejected():
    reply = client.post(
        "/api/v1/search",
        headers={"sec-fetch-site": "cross-site"},
        json={"query": "local search", "mode": "exact"},
    )
    assert reply.status_code == 403


def test_validation_does_not_echo_input():
    value = "private-input-" * 100
    response = client.post("/api/v1/search", json={"query": value, "mode": "exact"})
    assert response.status_code == 422
    assert value not in response.text


def test_file_list_counts_text_and_visual_index_once_for_ocr_image(tmp_path, monkeypatch):
    path = tmp_path / "scan.png"
    primary = {"file_path": str(path), "file_name": path.name, "file_type": "image",
               "metadata": {"content_source": "clip_image"}}
    ocr = {**primary, "metadata": {"content_source": "ocr", "searchable_text": "private"}}
    indexer = SimpleNamespace(
        image_vector_db=SimpleNamespace(list_metadata=lambda: [primary]),
        text_vector_db=SimpleNamespace(list_metadata=lambda: [ocr, ocr]),
    )
    monkeypatch.setitem(app.dependency_overrides, get_indexing_service, lambda: indexer)
    response = client.get("/api/v1/files")
    assert response.status_code == 200
    assert response.json()["count"] == 1
    assert response.json()["files"][0]["metadata"] == {
        "content_source": "clip_image", "visual_indexed": True, "text_indexed": True, "ocr_indexed": True,
    }
    assert "coverage" not in primary and "coverage" not in ocr
