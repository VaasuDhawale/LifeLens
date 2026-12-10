# 06 — Cross-Device Architecture

## Design Principles
- **Disabled by Default:** `Settings.enable_remote_access` defaults to `False`. No unauthenticated API is ever exposed, and the Windows desktop app continues binding to `127.0.0.1`.
- **Strict Separation:** Desktop endpoints (`/api/v1/files`, `/api/v1/index`, `/api/v1/search`, `/api/v1/clusters`) remain **loopback-only** even when `enable_remote_access=True`.
- **Private Network Only:** `is_private_or_loopback_ip` restricts `/api/v1/remote/*` to RFC1918 (`10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16`), ULA, and loopback peers.

## Implemented Components (`app/cross_device.py`, `routes/remote.py`)
1. **Short-Lived Pairing Challenges (`PairingManager`):**
   - Initiated only from localhost (`POST /api/v1/remote/pair/challenge`).
   - Generates a 6-digit code + `challenge_id` with 120s TTL, single-use consumption, and 5-attempt lockout.
2. **Revocable Device Credentials (`DeviceRegistry`):**
   - Completed via `POST /api/v1/remote/pair/complete` from the mobile device on the LAN.
   - Issues an `ll_` bearer token; stores only its SHA-256 hash on disk via atomic temp-file + `os.replace`.
   - Immediate revocation via `DELETE /api/v1/remote/devices/{device_id}` (localhost-only).
3. **Read-Only Permission Scopes & Folder Sharing:**
   - Default scopes: `search:read`, `files:read`, `preview:read` (no upload, delete, or index mutation).
   - `Settings.remote_shared_roots` restricts which indexed files are visible or previewable remotely.
4. **Opaque File Identifiers (`opaque_file_id`):**
   - Maps local Windows paths to 24-char HMAC-SHA256 IDs so raw filesystem paths (`P:\...`, `C:\Users\...`) are never transmitted to mobile clients.
5. **Rate Limiting (`SlidingWindowRateLimiter`):**
   - Bounds per-device requests (default 60 req/min) and pairing attempts (`429 Too Many Requests`).
6. **Connection Status (`GET /api/v1/remote/status`):**
   - Localhost-only status endpoint reporting `enabled`, `read_only`, `shared_roots_count`, and `paired_devices_count`.

## Transport Recommendation for Next Phase
- Use local TLS (self-signed pinned cert or Tailscale/WireGuard private mesh HTTPS) when activating remote access on a LAN so bearer tokens are never sent over plaintext Wi-Fi.
