# Phase 05 — Vector Store Abstraction (`SqliteEmbeddingStore`)

## Implementation
- File: [SqliteEmbeddingStore.kt](file:///P:/New project 2/frontend/android/app/src/main/java/com/vaasudhawale/lifelens/vectorsearch/SqliteEmbeddingStore.kt)

## Behavior
- Persists 384-dim L2-normalized embeddings in Room (`EmbeddingEntity`) keyed by `contentId`, `chunkId`, `modelId`, and `modelRevision`.
- Validates `ModelProfile` compatibility before querying/inserting vectors.
- Performs fast in-memory dot-product similarity scoring (equivalent to cosine similarity for L2-normalized vectors) and returns top-K chunk matches.
