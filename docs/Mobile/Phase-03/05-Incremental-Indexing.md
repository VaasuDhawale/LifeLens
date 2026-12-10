# 05 — Incremental Indexing (`IndexingRepository.kt`)

## Processing State Machine (`IndexingState`)
`DISCOVERED`, `QUEUED`, `PROCESSING`, `METADATA_INDEXED`, `CONTENT_EXTRACTED`, `READY_FOR_EMBEDDING`, `FAILED`, `CANCELLED`, `UNAVAILABLE`, `PERMISSION_REVOKED`, `UNSUPPORTED`.

## Change Handling
- **New Files:** Inspected, hashed via `ContentHasher`, linked to `ContentEntity`, and bounded `.txt`/`.md` files (`<= 256 KB`) are NFC-normalized into `DocumentChunkEntity` rows (no PDF extraction, OCR, or AI embeddings yet).
- **Unchanged Files:** When `sizeBytes` and `modifiedAt > 0` match and `contentHash != null` with a completed state, hashing and extraction are skipped; only `lastObservedAt` is updated.
- **Modified Files:** Re-hashed; if `contentHash` changed, `PreviewManager.invalidateFile` clears stale thumbnails/previews and updates `content_id`.
- **Deleted Files:** Removed from `files` (and orphaned `contents` cleaned up) **only** when a full scan completes without cancellation or permission revocation. Original files on disk are never deleted.
- **Permission Revoked:** Marks source unavailable and files `PERMISSION_REVOKED`, logs a privacy-safe `IndexingErrorEntity`, and stops scanning.
