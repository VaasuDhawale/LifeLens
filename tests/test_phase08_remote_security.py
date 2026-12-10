from __future__ import annotations

from datetime import datetime, timedelta, timezone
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
                score=0.92,
                snippet=f"Matched {req.query} in {p.name}",
                metadata={"file_type": "text", "match_sources": ["exact"]},
            )
            for p in self._files
        ]
        return SimpleNamespace(query=req.query, results=results)


def _build_test_client(tmp_path: Path, shared_dir: Path, private_dir: Path, monkeypatch):
    shared_file = shared_dir / "notes.txt"
    shared_file.write_text("DAX formulas for Power BI", encoding="utf-8")
    private_file = private_dir / "secret.txt"
    private_file.write_text("DAX private secret", encoding="utf-8")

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
    pairing = PairingManager(ttl_seconds=120)
    shared_reg = SharedSourceRegistry(tmp_path / "shared.json")
    audit = RemoteAuditLogger(tmp_path / "audit.jsonl")
    limiter = SlidingWindowRateLimiter(max_requests=60)
    indexer = SimpleNamespace(
        text_vector_db=_FakeVectorDb([shared_file, private_file]),
        image_vector_db=_FakeVectorDb([]),
    )
    search_svc = _FakeSearchService([shared_file, private_file])

    app.dependency_overrides[get_settings] = lambda: settings
    app.dependency_overrides[get_device_registry] = lambda: registry
    app.dependency_overrides[get_pairing_manager] = lambda: pairing
    app.dependency_overrides[get_shared_source_registry] = lambda: shared_reg
    app.dependency_overrides[get_remote_audit_logger] = lambda: audit
    app.dependency_overrides[get_remote_rate_limiter] = lambda: limiter
    app.dependency_overrides[get_indexing_service] = lambda: indexer
    app.dependency_overrides[get_search_service] = lambda: search_svc
    return (
        TestClient(app, base_url="http://localhost", client=("192.168.1.44", 51000)),
        TestClient(app, base_url="http://localhost", client=("127.0.0.1", 51001)),
        shared_file,
        private_file,
        registry,
    )


def test_pending_approval_rotation_scopes_and_reverse_proxy_isolation(tmp_path: Path, monkeypatch) -> None:
    shared_dir = tmp_path / "shared"
    private_dir = tmp_path / "private"
    shared_dir.mkdir()
    private_dir.mkdir()
    try:
        remote_client, local_client, shared_file, private_file, registry = _build_test_client(tmp_path, shared_dir, private_dir, monkeypatch)
        _run_security_flow(remote_client, local_client, shared_file, private_file, registry)
    finally:
        get_settings.cache_clear()


def _run_security_flow(remote_client, local_client, shared_file, private_file, registry) -> None:

    # 1. Reverse-proxy spoofed forwarding headers cannot access desktop admin routes even from 127.0.0.1
    assert local_client.get("/api/v1/remote/devices", headers={"x-forwarded-for": "10.0.0.5"}).status_code == 403
    assert local_client.post(
        "/api/v1/remote/pair/challenge",
        json={"device_name": "Spoof"},
        headers={"x-forwarded-for": "10.0.0.5"},
    ).status_code == 403

    # 2. Laptop creates pairing challenge; remote client submits -> pending_approval (no token yet!)
    ch_res = local_client.post("/api/v1/remote/pair/challenge", json={"device_name": "Pixel 8"})
    assert ch_res.status_code == 200, ch_res.text
    ch = ch_res.json()
    req = remote_client.post(
        "/api/v1/remote/pair/request",
        json={"challenge_id": ch["challenge_id"], "code": ch["code"]},
    )
    assert req.status_code == 200
    assert req.json()["status"] == "pending_approval"
    assert "token" not in req.json()

    # Before approval, pickup returns pending_approval without token
    poll1 = remote_client.get(f"/api/v1/remote/pair/status/{ch['challenge_id']}").json()
    assert poll1["status"] == "pending_approval"
    assert "token" not in poll1

    # Laptop approves -> one-time token pickup succeeds once
    pending_list = local_client.get("/api/v1/remote/pair/pending").json()["pending"]
    assert len(pending_list) == 1
    assert local_client.post(f"/api/v1/remote/pair/{ch['challenge_id']}/approve").status_code == 200

    poll2 = remote_client.get(f"/api/v1/remote/pair/status/{ch['challenge_id']}").json()
    assert poll2["status"] == "approved"
    token = poll2["token"]
    assert token.startswith("ll_")
    assert remote_client.get(f"/api/v1/remote/pair/status/{ch['challenge_id']}").status_code == 404

    # 3. Remote search returns ONLY shared file, excludes private file
    sr = remote_client.get("/api/v1/remote/search", params={"q": "DAX", "mode": "exact"}, headers={"Authorization": f"Bearer {token}"})
    assert sr.status_code == 200
    body = sr.json()
    assert body["count"] == 1
    assert body["results"][0]["file_name"] == "notes.txt"
    fid = body["results"][0]["file_id"]

    # 4. Least privilege: files:download rejected without explicit scope; preview works
    assert remote_client.get(f"/api/v1/remote/files/{fid}/preview", headers={"Authorization": f"Bearer {token}"}).status_code == 200
    assert remote_client.get(f"/api/v1/remote/files/{fid}/download", headers={"Authorization": f"Bearer {token}"}).status_code == 401

    # 5. Token rotation invalidates old token immediately
    rot = remote_client.post("/api/v1/remote/auth/rotate", headers={"Authorization": f"Bearer {token}"})
    assert rot.status_code == 200
    new_token = rot.json()["token"]
    assert remote_client.get("/api/v1/remote/capabilities", headers={"Authorization": f"Bearer {token}"}).status_code == 401
    assert remote_client.get("/api/v1/remote/capabilities", headers={"Authorization": f"Bearer {new_token}"}).status_code == 200

    # 6. UNC & ADS paths rejected on shared-sources
    assert local_client.post("/api/v1/remote/shared-sources", json={"root_path": "\\\\evil\\share"}).status_code == 400
    assert local_client.post("/api/v1/remote/shared-sources", json={"root_path": "C:\\test:ads"}).status_code == 400

    # 7. Expired token rejected
    dev_id = poll2["device_id"]
    with registry._lock:
        d = registry._devices[dev_id]
        from app.cross_device import PairedDevice
        registry._devices[dev_id] = PairedDevice(
            device_id=d.device_id,
            device_name=d.device_name,
            token_hash=d.token_hash,
            scopes=d.scopes,
            created_at=d.created_at,
            revoked=False,
            expires_at=(datetime.now(timezone.utc) - timedelta(seconds=5)).isoformat(),
        )
    assert remote_client.get("/api/v1/remote/capabilities", headers={"Authorization": f"Bearer {new_token}"}).status_code == 401
