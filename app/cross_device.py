"""Foundational security primitives for explicitly enabled cross-device access.

Remote access is disabled by default (Settings.enable_remote_access = False).
When enabled, remote clients may only connect from private/loopback networks,
authenticate with revocable SHA-256-hashed bearer tokens obtained through
short-lived single-use pairing challenges, and access read-only endpoints
using opaque file identifiers scoped to explicitly shared folders.
"""

from __future__ import annotations

import hashlib
import hmac
import json
import os
import secrets
import time
from collections import defaultdict, deque
from dataclasses import dataclass
from datetime import datetime, timedelta, timezone
from ipaddress import ip_address
from pathlib import Path
from tempfile import NamedTemporaryFile
from threading import Lock
from typing import Iterable

DEFAULT_REMOTE_SCOPES = frozenset({"search:read", "files:read", "preview:read"})
ALL_REMOTE_SCOPES = frozenset({"search:read", "files:read", "preview:read", "files:download"})


def is_private_or_loopback_ip(host: str) -> bool:
    """Allow only RFC1918/ULA private networks and loopback addresses."""
    try:
        addr = ip_address(host.split("%", 1)[0])
    except ValueError:
        return False
    return bool(addr.is_loopback or addr.is_private) and not addr.is_unspecified and not addr.is_multicast


def hash_token(raw_token: str) -> str:
    return hashlib.sha256(raw_token.encode("utf-8")).hexdigest()


def opaque_file_id(file_path: str | Path, salt: str = "lifelens-opaque-id-v1") -> str:
    """Derive a deterministic opaque identifier so raw host paths are never exposed."""
    normalized = os.path.normcase(os.path.abspath(str(file_path)))
    return hmac.new(salt.encode("utf-8"), normalized.encode("utf-8"), hashlib.sha256).hexdigest()[:24]


@dataclass
class PairingChallenge:
    challenge_id: str
    code: str
    device_name: str
    scopes: tuple[str, ...]
    expires_at: float
    attempts: int = 0
    consumed: bool = False


@dataclass(frozen=True)
class PairedDevice:
    device_id: str
    device_name: str
    token_hash: str
    scopes: tuple[str, ...]
    created_at: str
    revoked: bool = False
    last_seen_at: str | None = None
    expires_at: str | None = None


@dataclass
class PendingPairing:
    challenge_id: str
    device_name: str
    scopes: tuple[str, ...]
    status: str  # "pending_approval" | "approved" | "rejected"
    created_at: str
    expires_at: float
    device_id: str | None = None
    one_time_token: str | None = None


class PairingManager:
    """Manage short-lived, single-use pairing challenges with attempt limits."""

    def __init__(self, ttl_seconds: int = 120, max_attempts: int = 5) -> None:
        self.ttl_seconds = ttl_seconds
        self.max_attempts = max_attempts
        self._challenges: dict[str, PairingChallenge] = {}
        self._lock = Lock()

    def create_challenge(
        self,
        device_name: str,
        scopes: Iterable[str] = DEFAULT_REMOTE_SCOPES,
    ) -> PairingChallenge:
        now = time.monotonic()
        clean_scopes = tuple(sorted(set(scopes) & DEFAULT_REMOTE_SCOPES)) or tuple(sorted(DEFAULT_REMOTE_SCOPES))
        challenge = PairingChallenge(
            challenge_id=secrets.token_urlsafe(16),
            code=f"{secrets.randbelow(1_000_000):06d}",
            device_name=device_name.strip()[:80] or "Mobile Device",
            scopes=clean_scopes,
            expires_at=now + self.ttl_seconds,
        )
        with self._lock:
            self._prune_expired(now)
            self._challenges[challenge.challenge_id] = challenge
        return challenge

    def verify_and_consume(self, challenge_id: str, code: str) -> PairingChallenge | None:
        now = time.monotonic()
        with self._lock:
            self._prune_expired(now)
            challenge = self._challenges.get(challenge_id)
            if challenge is None or challenge.consumed or now > challenge.expires_at:
                return None
            challenge.attempts += 1
            if challenge.attempts > self.max_attempts:
                self._challenges.pop(challenge_id, None)
                return None
            if not hmac.compare_digest(challenge.code, code.strip()):
                if challenge.attempts >= self.max_attempts:
                    self._challenges.pop(challenge_id, None)
                return None
            challenge.consumed = True
            self._challenges.pop(challenge_id, None)
            return challenge

    def _prune_expired(self, now: float) -> None:
        expired = [cid for cid, item in self._challenges.items() if item.consumed or now > item.expires_at]
        for cid in expired:
            self._challenges.pop(cid, None)
        if hasattr(self, "_pending"):
            exp_p = [cid for cid, item in self._pending.items() if now > item.expires_at]
            for cid in exp_p:
                self._pending.pop(cid, None)

    def submit_for_approval(self, challenge_id: str, code: str, device_name: str | None = None) -> PendingPairing | None:
        if not hasattr(self, "_pending"):
            self._pending: dict[str, PendingPairing] = {}
        challenge = self.verify_and_consume(challenge_id, code)
        if challenge is None:
            return None
        now = time.monotonic()
        pending = PendingPairing(
            challenge_id=challenge.challenge_id,
            device_name=(device_name or challenge.device_name).strip()[:80] or "Mobile Device",
            scopes=challenge.scopes,
            status="pending_approval",
            created_at=datetime.now(timezone.utc).isoformat(),
            expires_at=now + self.ttl_seconds,
        )
        with self._lock:
            self._prune_expired(now)
            self._pending[challenge.challenge_id] = pending
        return pending

    def list_pending(self) -> list[dict]:
        if not hasattr(self, "_pending"):
            return []
        now = time.monotonic()
        with self._lock:
            self._prune_expired(now)
            return [
                {
                    "challenge_id": p.challenge_id,
                    "device_name": p.device_name,
                    "scopes": list(p.scopes),
                    "status": p.status,
                    "created_at": p.created_at,
                }
                for p in self._pending.values()
                if p.status == "pending_approval"
            ]

    def approve_pending(
        self,
        challenge_id: str,
        registry: "DeviceRegistry",
        scopes: Iterable[str] | None = None,
    ) -> PairedDevice | None:
        if not hasattr(self, "_pending"):
            return None
        now = time.monotonic()
        with self._lock:
            self._prune_expired(now)
            p = self._pending.get(challenge_id)
            if p is None or p.status != "pending_approval":
                return None
            granted_scopes = tuple(sorted(set(scopes) & ALL_REMOTE_SCOPES)) if scopes is not None else p.scopes
            device, raw_token = registry.register_device(p.device_name, granted_scopes or DEFAULT_REMOTE_SCOPES)
            p.status = "approved"
            p.device_id = device.device_id
            p.scopes = device.scopes
            p.one_time_token = raw_token
            return device

    def reject_pending(self, challenge_id: str) -> bool:
        if not hasattr(self, "_pending"):
            return False
        with self._lock:
            p = self._pending.get(challenge_id)
            if p is None or p.status != "pending_approval":
                return False
            p.status = "rejected"
            p.one_time_token = None
            return True

    def pickup_status(self, challenge_id: str) -> dict | None:
        if not hasattr(self, "_pending"):
            return None
        now = time.monotonic()
        with self._lock:
            self._prune_expired(now)
            p = self._pending.get(challenge_id)
            if p is None:
                return None
            payload = {
                "challenge_id": p.challenge_id,
                "status": p.status,
                "device_name": p.device_name,
                "scopes": list(p.scopes),
            }
            if p.status == "approved" and p.one_time_token is not None:
                payload["device_id"] = p.device_id
                payload["token"] = p.one_time_token
                p.one_time_token = None
                self._pending.pop(challenge_id, None)
            elif p.status == "rejected":
                self._pending.pop(challenge_id, None)
            return payload


class DeviceRegistry:
    """Persist paired remote devices with revocable SHA-256-hashed bearer tokens."""

    def __init__(self, store_path: Path) -> None:
        self.store_path = store_path
        self._lock = Lock()
        self._devices: dict[str, PairedDevice] = {}
        self._load()

    def register_device(
        self,
        device_name: str,
        scopes: Iterable[str],
        ttl_seconds: int = 30 * 24 * 3600,
    ) -> tuple[PairedDevice, str]:
        raw_token = f"ll_{secrets.token_urlsafe(32)}"
        device_id = f"dev_{secrets.token_hex(8)}"
        now_dt = datetime.now(timezone.utc)
        now = now_dt.isoformat()
        expires_at = (now_dt + timedelta(seconds=ttl_seconds)).isoformat()
        clean_scopes = tuple(sorted(set(scopes) & ALL_REMOTE_SCOPES)) or tuple(sorted(DEFAULT_REMOTE_SCOPES))
        device = PairedDevice(
            device_id=device_id,
            device_name=device_name.strip()[:80] or "Mobile Device",
            token_hash=hash_token(raw_token),
            scopes=clean_scopes,
            created_at=now,
            revoked=False,
            expires_at=expires_at,
        )
        with self._lock:
            self._devices[device_id] = device
            self._save()
        return device, raw_token

    def rotate_token(self, device_id: str, ttl_seconds: int = 30 * 24 * 3600) -> tuple[PairedDevice, str] | None:
        raw_token = f"ll_{secrets.token_urlsafe(32)}"
        now_dt = datetime.now(timezone.utc)
        expires_at = (now_dt + timedelta(seconds=ttl_seconds)).isoformat()
        with self._lock:
            device = self._devices.get(device_id)
            if device is None or device.revoked:
                return None
            updated = PairedDevice(
                device_id=device.device_id,
                device_name=device.device_name,
                token_hash=hash_token(raw_token),
                scopes=device.scopes,
                created_at=device.created_at,
                revoked=False,
                last_seen_at=now_dt.isoformat(),
                expires_at=expires_at,
            )
            self._devices[device_id] = updated
            self._save()
            return updated, raw_token

    def authenticate(self, raw_token: str, required_scope: str | None = None) -> PairedDevice | None:
        if not raw_token or not raw_token.startswith("ll_"):
            return None
        candidate_hash = hash_token(raw_token)
        now_dt = datetime.now(timezone.utc)
        with self._lock:
            for device_id, device in self._devices.items():
                if not device.revoked and hmac.compare_digest(device.token_hash, candidate_hash):
                    if device.expires_at:
                        try:
                            if now_dt > datetime.fromisoformat(device.expires_at):
                                return None
                        except ValueError:
                            return None
                    if required_scope and required_scope not in device.scopes:
                        return None
                    updated = PairedDevice(
                        device_id=device.device_id,
                        device_name=device.device_name,
                        token_hash=device.token_hash,
                        scopes=device.scopes,
                        created_at=device.created_at,
                        revoked=False,
                        last_seen_at=now_dt.isoformat(),
                        expires_at=device.expires_at,
                    )
                    self._devices[device_id] = updated
                    self._save()
                    return updated
        return None

    def revoke_device(self, device_id: str) -> bool:
        with self._lock:
            device = self._devices.get(device_id)
            if device is None:
                return False
            self._devices[device_id] = PairedDevice(
                device_id=device.device_id,
                device_name=device.device_name,
                token_hash=device.token_hash,
                scopes=device.scopes,
                created_at=device.created_at,
                revoked=True,
                last_seen_at=device.last_seen_at,
                expires_at=device.expires_at,
            )
            self._save()
            return True

    def list_devices(self) -> list[dict]:
        with self._lock:
            return [
                {
                    "device_id": d.device_id,
                    "device_name": d.device_name,
                    "scopes": list(d.scopes),
                    "created_at": d.created_at,
                    "revoked": d.revoked,
                    "last_seen_at": d.last_seen_at,
                    "expires_at": d.expires_at,
                }
                for d in self._devices.values()
            ]

    def _load(self) -> None:
        if not self.store_path.exists():
            return
        try:
            data = json.loads(self.store_path.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            return
        if not isinstance(data, list):
            return
        for item in data:
            if not isinstance(item, dict):
                continue
            try:
                device = PairedDevice(
                    device_id=str(item["device_id"]),
                    device_name=str(item["device_name"]),
                    token_hash=str(item["token_hash"]),
                    scopes=tuple(str(s) for s in item.get("scopes", ())),
                    created_at=str(item["created_at"]),
                    revoked=bool(item.get("revoked", False)),
                    last_seen_at=item.get("last_seen_at"),
                    expires_at=item.get("expires_at"),
                )
                self._devices[device.device_id] = device
            except KeyError:
                continue

    def _save(self) -> None:
        self.store_path.parent.mkdir(parents=True, exist_ok=True)
        payload = json.dumps(
            [
                {
                    "device_id": d.device_id,
                    "device_name": d.device_name,
                    "token_hash": d.token_hash,
                    "scopes": list(d.scopes),
                    "created_at": d.created_at,
                    "revoked": d.revoked,
                    "last_seen_at": d.last_seen_at,
                }
                for d in self._devices.values()
            ],
            indent=2,
        )
        temp_path: Path | None = None
        try:
            with NamedTemporaryFile("w", encoding="utf-8", dir=self.store_path.parent, delete=False) as tmp:
                temp_path = Path(tmp.name)
                tmp.write(payload)
                tmp.flush()
                os.fsync(tmp.fileno())
            os.replace(temp_path, self.store_path)
        finally:
            if temp_path is not None:
                temp_path.unlink(missing_ok=True)


class SlidingWindowRateLimiter:
    """In-memory per-client sliding-window rate limiter for remote API calls."""

    def __init__(self, max_requests: int = 60, window_seconds: float = 60.0) -> None:
        self.max_requests = max_requests
        self.window_seconds = window_seconds
        self._buckets: dict[str, deque[float]] = defaultdict(deque)
        self._lock = Lock()

    def allow(self, client_key: str) -> bool:
        now = time.monotonic()
        cutoff = now - self.window_seconds
        with self._lock:
            bucket = self._buckets[client_key]
            while bucket and bucket[0] < cutoff:
                bucket.popleft()
            if len(bucket) >= self.max_requests:
                return False
            bucket.append(now)
            return True


@dataclass(frozen=True)
class SharedSource:
    source_id: str
    root_path: str
    display_name: str
    enabled: bool
    created_at: str


class SharedSourceRegistry:
    """Persist explicitly shared laptop folders for remote read-only search."""

    def __init__(self, store_path: Path) -> None:
        self.store_path = store_path
        self._lock = Lock()
        self._sources: dict[str, SharedSource] = {}
        self._load()

    def add_source(self, root_path: Path, display_name: str | None = None) -> SharedSource:
        resolved = root_path.resolve(strict=True)
        if not resolved.is_dir():
            raise ValueError("Shared folder must be an existing directory.")
        source_id = f"shr_{opaque_file_id(resolved)[:12]}"
        label = (display_name or resolved.name or "Shared Folder").strip()[:80]
        src = SharedSource(
            source_id=source_id,
            root_path=str(resolved),
            display_name=label,
            enabled=True,
            created_at=datetime.now(timezone.utc).isoformat(),
        )
        with self._lock:
            self._sources[source_id] = src
            self._save()
        return src

    def remove_source(self, source_id: str) -> bool:
        with self._lock:
            removed = self._sources.pop(source_id, None)
            if removed is None:
                return False
            self._save()
            return True

    def list_sources(self) -> list[dict]:
        with self._lock:
            return [
                {
                    "source_id": s.source_id,
                    "display_name": s.display_name,
                    "enabled": s.enabled,
                    "created_at": s.created_at,
                    "root_path": s.root_path,
                }
                for s in self._sources.values()
            ]

    def effective_roots(self, config_roots: Iterable[Path]) -> list[tuple[str, str, Path]]:
        out: list[tuple[str, str, Path]] = []
        seen: set[str] = set()
        for p in config_roots:
            key = os.path.normcase(os.path.abspath(str(p)))
            if key not in seen:
                seen.add(key)
                out.append((f"shr_{opaque_file_id(p)[:12]}", p.name or "Shared Folder", p))
        with self._lock:
            for s in self._sources.values():
                if not s.enabled:
                    continue
                p = Path(s.root_path)
                key = os.path.normcase(os.path.abspath(str(p)))
                if key not in seen:
                    seen.add(key)
                    out.append((s.source_id, s.display_name, p))
        return out

    def _load(self) -> None:
        if not self.store_path.exists():
            return
        try:
            data = json.loads(self.store_path.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            return
        if not isinstance(data, list):
            return
        for item in data:
            if not isinstance(item, dict):
                continue
            try:
                src = SharedSource(
                    source_id=str(item["source_id"]),
                    root_path=str(item["root_path"]),
                    display_name=str(item["display_name"]),
                    enabled=bool(item.get("enabled", True)),
                    created_at=str(item["created_at"]),
                )
                self._sources[src.source_id] = src
            except KeyError:
                continue

    def _save(self) -> None:
        self.store_path.parent.mkdir(parents=True, exist_ok=True)
        payload = json.dumps(
            [
                {
                    "source_id": s.source_id,
                    "root_path": s.root_path,
                    "display_name": s.display_name,
                    "enabled": s.enabled,
                    "created_at": s.created_at,
                }
                for s in self._sources.values()
            ],
            indent=2,
        )
        self.store_path.write_text(payload, encoding="utf-8")


class RemoteAuditLogger:
    """Privacy-safe append-only audit log for cross-device security events."""

    def __init__(self, log_path: Path) -> None:
        self.log_path = log_path
        self._lock = Lock()

    def record(self, event: str, device_id: str | None = None, detail: str = "") -> None:
        entry = {
            "ts": datetime.now(timezone.utc).isoformat(),
            "event": event,
            "device_id": device_id,
            "detail": detail[:160],
        }
        line = json.dumps(entry) + "\n"
        with self._lock:
            self.log_path.parent.mkdir(parents=True, exist_ok=True)
            with self.log_path.open("a", encoding="utf-8") as fh:
                fh.write(line)

    def recent(self, limit: int = 30) -> list[dict]:
        with self._lock:
            if not self.log_path.exists():
                return []
            lines = self.log_path.read_text(encoding="utf-8").splitlines()
        out = []
        for raw in lines[-limit:]:
            try:
                out.append(json.loads(raw))
            except ValueError:
                continue
        return list(reversed(out))
