# 08 — Data Integrity and Recovery

- **Interrupted Job Recovery:** On startup (`IndexingRepository.ensureInitialized`), `recoverInterruptedJobs()` transitions any `QUEUED` or `RUNNING` `IndexingJobEntity` rows (and `SCANNING` sources) to `CANCELLED` inside a Room transaction without deleting or resetting the database.
- **Transactional Commits:** Source reconciliation, deleted-file cleanup, orphan content removal, and job completion commit atomically inside `db.runInTransaction`.
- **Cancelled Scans:** Never trigger deleted-file pruning.
- **Legacy Migration:** Phase 02 `sources_registry.json` is imported non-destructively into Room once.
