# 05 — Security Hardening

## OWASP-Oriented Review & Controls Verified

| Threat / Category | Control in Place | Status |
| --- | --- | --- |
| **Path Traversal & Symlinks** | `app/local_files.py`: `request_path` rejects `..`, `\\`, `//`, control chars, alternate streams (`:`); `check_no_links` rejects symlinks and Windows reparse points via `lstat()`. | ✅ Verified |
| **Arbitrary File Preview / Access** | `routes/files.py` (`preview_file`) and `routes/remote.py` (`remote_preview`) only serve files present in the indexed vector store (and within `remote_shared_roots` for remote). | ✅ Verified |
| **Active Content / XSS** | `.svg` rejected (415); `.htm`/`.html`/`.xml` forced to `text/plain`; `X-Content-Type-Options: nosniff` + `X-Frame-Options: SAMEORIGIN` + `Referrer-Policy: no-referrer`. | ✅ Verified |
| **Decompression Bombs** | Images capped at 32M px (`app/uploads.py`), 40M px (`image_embedding.py`), 25M px (`ocr.py`). DOCX capped at 4,096 zip entries and 100 MB uncompressed; XML `<!DOCTYPE`/`<!ENTITY` rejected. | ✅ Verified |
| **Request Smuggling / DoS** | `LocalHTTPPolicy` enforces `Content-Length` limits (64 KB JSON, `max_upload_bytes + 1 MB` uploads) and rejects `Transfer-Encoding` on `POST`/`PUT`/`PATCH` (411). | ✅ Fixed & Tested |
| **CSRF / Origin Spoofing** | Strict `Origin` allowlist + `Sec-Fetch-Site: cross-site` rejection on state-changing requests. | ✅ Verified |
| **Remote Token Security** | Bearer tokens (`ll_...`) stored only as SHA-256 hashes in `storage/remote_devices.json`; constant-time `hmac.compare_digest` verification; instant revocation via `DELETE /api/v1/remote/devices/{device_id}`. | ✅ Implemented & Tested |
| **Network Exposure** | `enable_remote_access=False` by default; `is_private_or_loopback_ip` blocks public IPs even when enabled; desktop management endpoints strictly require loopback. | ✅ Implemented & Tested |
