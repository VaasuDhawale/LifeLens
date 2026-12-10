# Phase 06 — Multimodal Hybrid Ranking

## Implementations
- [HybridSearchEngine.kt](file:///P:/New%20project%202/frontend/android/app/src/main/java/com/vaasudhawale/lifelens/search/HybridSearchEngine.kt)
- [LocalSearchEngine.kt](file:///P:/New%20project%202/frontend/android/app/src/main/java/com/vaasudhawale/lifelens/search/LocalSearchEngine.kt)
- [QueryProcessor.kt](file:///P:/New%20project%202/frontend/android/app/src/main/java/com/vaasudhawale/lifelens/search/QueryProcessor.kt)

## Fusion Design
- Weighted Reciprocal Rank Fusion (`RRF_K = 20.0`):
  - `LEXICAL_WEIGHT = 1.2` (`KeywordSearchEngine`)
  - `SEMANTIC_WEIGHT = 1.0` (`SemanticSearchEngine` — Phase 05 `multilingual-e5-small`)
  - `VISUAL_WEIGHT = 0.9` (`VisualSearchEngine` — Phase 06 `CLIP-ViT-B-32`)
- Each channel applies its own calibrated relevance threshold independently before entering RRF fusion; raw BM25, E5 cosine, and CLIP cosine scores are never added directly.
- Technical queries (e.g. `"DAX formulas"`) rank `bi_measures.md` #1 ahead of all photos.
