# 05 — Database Integrity & Performance

- **Room Schema (`version = 4`):** Full non-destructive migration chain `MIGRATION_1_2` -> `MIGRATION_2_3` -> `MIGRATION_3_4`.
- **Cascade Fix Preserved:** `FileDao.updateFileMetadataAndContent` performs targeted SQL `UPDATE` instead of `OnConflictStrategy.REPLACE`, preserving `lexical_postings` and `lexical_doc_stats` (`Phase10SecurityAndAccuracyTest` verified).
- **Memory Optimization (P1-02 Fixed):** `EmbeddingEngine` and `VisualEmbeddingEngine` mutually unload each other's ONNX session (`invalidateCache()` / `resetCache()`) when initialized, preventing simultaneous ~270 MB ONNX session residency on mobile RAM.
- **Sequential Regression Note:** Running Python/FAISS and Gradle sequentially eliminated the transient Windows `faiss` `_swigfaiss` DLL initialization failure.
