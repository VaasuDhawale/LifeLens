# Phase 06 — Persistent Image Embeddings & Incremental Indexing

## Implementations
- Pipeline: [VisualEmbeddingPipeline.kt](file:///P:/New%20project%202/frontend/android/app/src/main/java/com/vaasudhawale/lifelens/visual/VisualEmbeddingPipeline.kt)
- Worker: [VisualEmbeddingWorker.kt](file:///P:/New%20project%202/frontend/android/app/src/main/java/com/vaasudhawale/lifelens/visual/VisualEmbeddingWorker.kt)

## Behavior
- Persists 512-dim L2-normalized visual vectors in Room (`embeddings` table) under `modality = "visual"`, `modelId = "laion/CLIP-ViT-B-32-laion2B-s34B-b79K"`, completely isolated from Phase 05 `text` embeddings.
- Incremental & deduplicated: checks both DB and in-batch `contentId`s so duplicate photos reuse existing visual vectors (`reusedImages`), modified photos with new `contentId` generate fresh vectors, and failed/unsupported images are marked `FAILED`/`UNSUPPORTED` (never falsely marked indexed).
- Background execution via `WorkManager` with battery-not-low and optional charging-only constraints, checkpointing in `IndexingJobEntity`, and cooperative cancellation.
