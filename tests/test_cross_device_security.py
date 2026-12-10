from pathlib import Path

from fastapi.testclient import TestClient

from app.config import get_settings
from app.cross_device import (
    DeviceRegistry,
    PairingManager,
    SlidingWindowRateLimiter,
    is_private_or_loopback_ip,
    opaque_file_id,
)
from app.main import create_app


def test_private_or_loopback_ip_validation():
    assert is_private_or_loopback_ip("127.0.0.1") is True
    assert is_private_or_loopback_ip("::1") is True
    assert is_private_or_loopback_ip("192.168.1.42") is True
    assert is_private_or_loopback_ip("10.0.0.15") is True
    assert is_private_or_loopback_ip("172.16.5.9") is True
    assert is_private_or_loopback_ip("8.8.8.8") is False
    assert is_private_or_loopback_ip("1.1.1.1") is False
    assert is_private_or_loopback_ip("0.0.0.0") is False
    assert is_private_or_loopback_ip("not-an-ip") is False


def test_pairing_challenge_single_use_and_attempt_limit():
    manager = PairingManager(ttl_seconds=120, max_attempts=3)
    challenge = manager.create_challenge("Pixel 9")

    assert manager.verify_and_consume(challenge.challenge_id, "000000" if challenge.code != "000000" else "999999") is None
    consumed = manager.verify_and_consume(challenge.challenge_id, challenge.code)
    assert consumed is not None
    assert consumed.device_name == "Pixel 9"
    assert manager.verify_and_consume(challenge.challenge_id, challenge.code) is None

    locked = manager.create_challenge("Attacker")
    wrong = "000000" if locked.code != "000000" else "999999"
    for _ in range(3):
        assert manager.verify_and_consume(locked.challenge_id, wrong) is None
    assert manager.verify_and_consume(locked.challenge_id, locked.code) is None


def test_device_registry_hashes_tokens_and_supports_revocation(tmp_path: Path):
    store = tmp_path / "devices.json"
    registry = DeviceRegistry(store)
    device, raw_token = registry.register_device("Android Phone", {"search:read", "preview:read", "admin:write"})

    assert "admin:write" not in device.scopes
    assert raw_token not in store.read_text(encoding="utf-8")
    assert registry.authenticate(raw_token, required_scope="search:read") is not None
    assert registry.authenticate(raw_token, required_scope="admin:write") is None

    assert registry.revoke_device(device.device_id) is True
    assert registry.authenticate(raw_token, required_scope="search:read") is None


def test_rate_limiter_enforces_window_cap():
    limiter = SlidingWindowRateLimiter(max_requests=2, window_seconds=60.0)
    assert limiter.allow("dev_1") is True
    assert limiter.allow("dev_1") is True
    assert limiter.allow("dev_1") is False


def test_opaque_file_id_is_deterministic_and_hides_paths():
    path = Path("P:/New project 2/test_data/sample.txt")
    fid = opaque_file_id(path)
    assert len(fid) == 24
    assert "sample" not in fid
    assert "New project 2" not in fid
    assert fid == opaque_file_id(path)


def test_remote_access_disabled_by_default_and_security_headers(monkeypatch):
    monkeypatch.delenv("ENABLE_REMOTE_ACCESS", raising=False)
    get_settings.cache_clear()
    try:
        app = create_app()
        client = TestClient(app, base_url="http://127.0.0.1:8000", client=("127.0.0.1", 50000))

        status = client.get("/api/v1/remote/status")
        assert status.status_code == 200
        assert status.json()["enabled"] is False
        assert status.headers["x-frame-options"] == "SAMEORIGIN"
        assert status.headers["x-content-type-options"] == "nosniff"

        challenge = client.post("/api/v1/remote/pair/challenge", json={"device_name": "Phone"})
        assert challenge.status_code == 403

        smuggle = client.post(
            "/api/v1/search",
            content=b'{"query":"test"}',
            headers={"Content-Type": "application/json", "Transfer-Encoding": "chunked"},
        )
        assert smuggle.status_code == 411
    finally:
        get_settings.cache_clear()


def test_remote_pairing_and_network_isolation(monkeypatch, tmp_path: Path):
    monkeypatch.setenv("ENABLE_REMOTE_ACCESS", "true")
    monkeypatch.setenv("REMOTE_TOKEN_STORE_PATH", str(tmp_path / "devices.json"))
    get_settings.cache_clear()
    try:
        app = create_app()
        local_client = TestClient(app, base_url="http://127.0.0.1:8000", client=("127.0.0.1", 50000))
        lan_client = TestClient(app, base_url="http://127.0.0.1:8000", client=("192.168.1.50", 50000))
        public_client = TestClient(app, base_url="http://127.0.0.1:8000", client=("8.8.8.8", 50000))

        # Desktop endpoints remain strictly localhost-only even when remote access is enabled
        assert lan_client.get("/api/v1/files").status_code == 403
        assert lan_client.post("/api/v1/remote/pair/challenge", json={"device_name": "Phone"}).status_code == 403

        # Public IPs are always rejected even on remote endpoints
        assert public_client.get("/api/v1/remote/search?q=test").status_code == 403

        # Pairing initiated on localhost, completed from private LAN
        ch = local_client.post("/api/v1/remote/pair/challenge", json={"device_name": "Pixel 9"})
        assert ch.status_code == 200
        ch_data = ch.json()

        paired = lan_client.post(
            "/api/v1/remote/pair/complete",
            json={"challenge_id": ch_data["challenge_id"], "code": ch_data["code"]},
        )
        assert paired.status_code == 200
        token = paired.json()["token"]
        device_id = paired.json()["device_id"]

        # Unauthenticated remote search is rejected
        assert lan_client.get("/api/v1/remote/search?q=test").status_code == 401

        # Authenticated remote search succeeds (returns empty when no shared roots configured)
        res = lan_client.get(
            "/api/v1/remote/search?q=test",
            headers={"Authorization": f"Bearer {token}"},
        )
        assert res.status_code == 200
        assert res.json()["count"] == 0

        # Revocation immediately invalidates the device token
        rev = local_client.delete(f"/api/v1/remote/devices/{device_id}")
        assert rev.status_code == 200
        assert lan_client.get(
            "/api/v1/remote/search?q=test",
            headers={"Authorization": f"Bearer {token}"},
        ).status_code == 401
    finally:
        get_settings.cache_clear()
