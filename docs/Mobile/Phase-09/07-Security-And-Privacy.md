# 07 — Security & Privacy

- **Zero Credential Leakage:** Bearer tokens remain inside `CredentialStore` (Android Keystore AES-256-GCM) and are never exposed to WebView JavaScript.
- **Scope & Consent Enforcement:** `PHONE` scope never calls the laptop; similar-image upload to `/api/v1/remote/search/similar` requires explicit `allowRemoteImageUpload = true`; `/files/{id}/download` requires `files:download` scope and enforces `remote_max_download_bytes` (50 MiB).
- **Path & Integrity Guards:** `OfflineCacheManager.sanitizeFileName` rejects `..` and strips traversal/special characters; downloads stream to `.tmp/*.part` and verify `SHA-256` against `X-Content-SHA256` before committing to app-private `filesDir/offline_cache`.
- **Database Integrity:** Phase 07 targeted SQL `UPDATE` (`updateFileMetadataAndContent`) preserves `lexical_postings` and `lexical_doc_stats` without `REPLACE` cascade deletions.
- **Offline Revocation Limitation:** A disconnected phone cannot receive immediate laptop revocation until reconnected; upon any `401`/`403` response, cached copies transition to `ACCESS_REVOKED` (`REVOKED`), previews are blocked, and sync purges revoked copies by default.
