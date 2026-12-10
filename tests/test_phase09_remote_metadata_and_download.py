from __future__ import annotations

import hashlib
from pathlib import Path
from types import SimpleNamespace

from fastapi.testclient import TestClient

from app.cross_device import (
    DeviceRegistry,
    PairingManager,
    RemoteAuditLogger,
    SharedSourceRegistry,
    SlidingWindowRateLimiter,
)
from app.dependencies import (
    get_device_registry,
    get_indexing_service,
    get_pairing_manager,
    get_remote_audit_logger,
    get_remote_rate_limiter,
    get_search_service,
    get_settings,
    get_shared_source_registry,
)
from app.main import create_app


class _FakeVectorDb:
    def __init__(self, paths: list[Path]) -> None:
        self._records = [{"file_path": str(p)} for p in paths]

    def list_metadata(self) -> list[dict]:
        return list(self._records)


class _FakeSearchService:
    def __init__(self, files: list[Path]) -> None:
        self._files = files

    async def search(self, req):
        results = [
            SimpleNamespace(
                path=str(p),
                title=p.name,
                score=0.91,
                snippet=f"Matched {req.query} in {p.name}",
                metadata={"file_type": "text", "match_sources": ["exact"]},
            )
            for p in self._files
        ]
        return SimpleNamespace(query=req.query, results=results)


def test_remote_search_metadata_and_download_hash_headers(tmp_path: Path, monkeypatch) -> None:
    shared_dir = tmp_path / "shared"
    private_dir = tmp_path / "private"
    shared_dir.mkdir()
    private_dir.mkdir()

    shared_file = shared_dir / "goa_trip.txt"
    content = b"Goa trip itinerary: Calangute and Dudhsagar falls.\n"
    shared_file.write_bytes(content)
    expected_sha = hashlib.sha256(content).hexdigest()

    private_file = private_dir / "private_secret.txt"
    private_file.write_text("Unshared secret", encoding="utf-8")

    monkeypatch.setenv("ENABLE_REMOTE_ACCESS", "true")
    get_settings.cache_clear()
    settings = get_settings().model_copy(
        update={
            "enable_remote_access": True,
            "remote_shared_roots": [shared_dir],
            "remote_token_store_path": tmp_path / "devices.json",
            "remote_shared_sources_path": tmp_path / "shared.json",
            "remote_audit_log_path": tmp_path / "audit.jsonl",
        }
    )
    app = create_app()
    registry = DeviceRegistry(tmp_path / "devices.json")
    _, token = registry.register_device("Pixel 9", ["search:read", "files:read", "preview:read", "files:download"])
    _, read_only_token = registry.register_device("ReadOnly", ["search:read", "files:read"])

    app.dependency_overrides[get_settings] = lambda: settings
    app.dependency_overrides[get_device_registry] = lambda: registry
    app.dependency_overrides[get_pairing_manager] = lambda: PairingManager(ttl_seconds=120)
    app.dependency_overrides[get_shared_source_registry] = lambda: SharedSourceRegistry(tmp_path / "shared.json")
    app.dependency_overrides[get_remote_audit_logger] = lambda: RemoteAuditLogger(tmp_path / "audit.jsonl")
    app.dependency_overrides[get_remote_rate_limiter] = lambda: SlidingWindowRateLimiter(max_requests=60)
    app.dependency_overrides[get_indexing_service] = lambda: SimpleNamespace(
        text_vector_db=_FakeVectorDb([shared_file, private_file]),
        image_vector_db=_FakeVectorDb([]),
    )
    app.dependency_overrides[get_search_service] = lambda: _FakeSearchService([shared_file, private_file])

    client = TestClient(app, base_url="http://localhost", client=("192.168.1.50", 52000))
    headers = {"Authorization": f"Bearer {token}"}

    # 1. Search returns only shared file with SHA-256, size, source_id, and download_available
    sr = client.get("/api/v1/remote/search", params={"q": "Goa trip", "mode": "exact"}, headers=headers)
    assert sr.status_code == 200, sr.text
    body = sr.json()
    assert body["count"] == 1
    item = body["results"][0]
    assert item["file_name"] == "goa_trip.txt"
    assert item["content_sha256"] == expected_sha
    assert item["size_bytes"] == len(content)
    assert item["source_id"] is not None
    assert item["download_available"] is True

    # 2. Metadata endpoint returns sha256 and source_id
    fid = item["file_id"]
    meta = client.get(f"/api/v1/remote/files/{fid}/metadata", headers=headers)
    assert meta.status_code == 200
    assert meta.json()["sha256"] == expected_sha
    assert meta.json()["source_id"] == item["source_id"]

    # 3. Download without files:download scope is rejected (401/403)
    denied = client.get(
        f"/api/v1/remote/files/{fid}/download",
        headers={"Authorization": f"Bearer {read_only_token}"},
    )
    assert denied.status_code in {401, 403}

    # 4. Authorized download returns exact bytes and X-Content-SHA256 header
    dl = client.get(f"/api/v1/remote/files/{fid}/download", headers=headers)
    assert dl.status_code == 200
    assert dl.content == content
    assert dl.headers.get("X-Content-SHA256") == expected_sha
