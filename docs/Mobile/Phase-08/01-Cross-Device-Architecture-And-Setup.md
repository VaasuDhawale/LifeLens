# Phase 08 — Cross-Device Architecture & Setup Guide

## 1. Trust Boundary & Two-Environment Separation

LifeLens keeps two independent search environments:

1. **Phone Local:** Room/SQLite index, offline OCR, on-device ONNX embeddings (`multilingual-e5-small` + CLIP ViT-B/32). Operates with zero laptop or network dependency.
2. **Laptop Remote:** Existing FastAPI backend (`routes/remote.py`) over private HTTPS (`ENABLE_REMOTE_ACCESS=false` by default).

Reverse-proxy headers are checked by `_has_proxy_headers` in `app/http_policy.py` and `_require_loopback` in `routes/remote.py` so proxied remote requests cannot impersonate localhost (`127.0.0.1`).

## 2. Pairing, Credentials & Shared Folders

- **Pairing flow:**
  1. Laptop UI (`DesktopMobileAccessCard.tsx`) requests a short-lived challenge via `/api/v1/remote/pair/challenge`.
  2. Android `SecureLaptopClient` submits the pairing request to `/api/v1/remote/pair/request` and polls `/api/v1/remote/pair/status/{id}`.
  3. Laptop user explicitly approves or rejects via `/api/v1/remote/pair/{id}/approve` or `/api/v1/remote/pair/{id}/reject`.
  4. Android stores the issued device token in `CredentialStore.kt` encrypted with Android Keystore AES-256-GCM.
- **Token lifecycle:** 30-day default TTL (`remote_token_ttl_seconds`), token rotation via `/api/v1/remote/auth/rotate`, immediate revocation, and `ACCESS_REVOKED` state transition on `401` responses.
- **Shared folder scoping:** `SharedSourceRegistry` (`app/cross_device.py`) restricts remote search, metadata, thumbnails, previews, and downloads (`files:download` scope, 50 MiB cap via `remote_max_download_bytes`) to explicitly authorized roots using opaque deterministic file IDs.

## 3. Enabling Remote Access Safely

1. Keep `ENABLE_REMOTE_ACCESS=false` unless pairing or searching from an authorized device.
2. Expose the laptop backend only over an authenticated private HTTPS tunnel (such as Tailscale Serve) — never enable public Funnel or cleartext non-loopback HTTP (`SecureLaptopClient.validateAndNormalizeBaseUrl` rejects cleartext non-loopback URLs).
3. Approve only authorized shared folders in Desktop Settings before searching from the Android `Devices` / `Laptop` scope.
