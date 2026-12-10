# 07 — Vector Storage Architecture (`VectorInfrastructure.kt`)

- **Interfaces:** `EmbeddingStore`, `VectorIndex`, `ModelProfile`, `VectorRecord`, `VectorSearchMatch`.
- **Provisional Storage Design:** `SqliteEmbeddingStore` persists L2-normalized IEEE-754 little-endian `FloatArray` blobs (`VectorCodec`) in Room's `embeddings` table alongside `model_registry` metadata, and performs exact cosine top-k search (`ExactCosineVectorIndex`) suitable for small-to-medium mobile collections. (Future ANN / HNSW indexing remains provisional until on-device benchmarking in Phase 05/06.)
- **Strict Model Compatibility:** `validateModelProfile` rejects mismatched `modelRevision`, `dimension`, `modality`, or non-finite values, preventing incompatible vectors from ever mixing. Desktop FAISS indexes remain completely separate.
