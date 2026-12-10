# 03 — Content Hashing (`ContentHasher.kt`)

- **Streaming Implementation:** `ContentHasher.hashContentUri` opens `ContentResolver.openInputStream(uri)` and hashes in `8 KB` chunks (`MessageDigest.getInstance("SHA-256")`) without loading whole files into memory.
- **Bounds & Cancellation:** Enforces `DEFAULT_MAX_FILE_BYTES = 50 MB`, checks `AtomicBoolean` cancellation on every buffer read, and verifies `bytesRead == expectedSizeBytes` plus post-read `OpenableColumns.SIZE` to detect files modified mid-hash (`FILE_CHANGED`, `retryable = true`).
- **Safe Resource Cleanup:** All streams are closed via Kotlin `use {}`.
