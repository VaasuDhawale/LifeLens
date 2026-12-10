# 06 — Background Job Management (`IndexingWorker.kt`)

- **WorkManager `2.9.0`:** `IndexingWorker` extends `Worker`, honors `isStopped` / `onStopped()` by setting `AtomicBoolean` cancellation, and configures `BackoffPolicy.EXPONENTIAL` (15s initial delay, max 3 retries).
- **Job Deduplication:** `enqueueSourceIndexing` uses `enqueueUniqueWork("lifelens_index_<sourceId|all>", ExistingWorkPolicy.KEEP, request)`.
- **Cancellation:** `cancelSourceIndexing` cancels unique WorkManager work alongside in-memory `AtomicBoolean` tokens in `LifeLensNativePlugin`.
- **Offline:** Requires zero network constraints (`NetworkType.NOT_REQUIRED`).
