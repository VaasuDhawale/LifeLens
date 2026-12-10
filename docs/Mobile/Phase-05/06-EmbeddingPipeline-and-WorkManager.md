# Phase 05 — Incremental `EmbeddingPipeline` & `EmbeddingWorker`

## Implementations
- Pipeline: [EmbeddingPipeline.kt](file:///P:/New%20project%202/frontend/android/app/src/main/java/com/vaasudhawale/lifelens/embeddings/EmbeddingPipeline.kt)
- Background Worker: [EmbeddingWorker.kt](file:///P:/New%20project%202/frontend/android/app/src/main/java/com/vaasudhawale/lifelens/embeddings/EmbeddingWorker.kt)

## Pipeline Behavior
- Processes accessible files in `CONTENT_EXTRACTED` or `READY_FOR_EMBEDDING` states.
- **Duplicate Content Reuse:** Checks `db.embeddingDao().listForContentAndModel(contentId, modelId, modelRevision)` before running ONNX inference. Duplicate files sharing `contentId` reuse existing vectors (`reusedFiles`) without re-computing embeddings.
- Supports cooperative cancellation via `AtomicBoolean` and background execution via Android `WorkManager` (`EmbeddingWorker`).
- Observed benchmark in `Phase05SemanticAndHybridTest`: `EMBED_7DOCS_MS = 905 ms` (8 unique contents processed, 1 duplicate reused; second run: `0` processed, `9` reused).
