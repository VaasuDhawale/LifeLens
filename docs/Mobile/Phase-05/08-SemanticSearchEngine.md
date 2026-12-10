# Phase 05 — `SemanticSearchEngine`

## Implementation
- File: [SemanticSearchEngine.kt](file:///P:/New project 2/frontend/android/app/src/main/java/com/vaasudhawale/lifelens/search/SemanticSearchEngine.kt)

## Behavior
- Embeds the normalized query using `EmbeddingEngine.embedQuery`.
- Retrieves top-K chunk vectors from `SqliteEmbeddingStore` and aggregates chunk scores to the `contentId` level using max chunk similarity.
- Filters out matches below `threshold` (`DEFAULT_SEMANTIC_THRESHOLD = 0.72` default, configurable per request).
- Enforces authorized-source filtering (`candidateFilesById`) so revoked or inaccessible files never appear in results.
- Generates contextual snippets from the highest-scoring chunk.
