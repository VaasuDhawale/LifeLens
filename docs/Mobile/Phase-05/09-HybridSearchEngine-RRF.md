# Phase 05 — `HybridSearchEngine` (Reciprocal Rank Fusion)

## Implementation
- File: [HybridSearchEngine.kt](file:///P:/New%20project%202/frontend/android/app/src/main/java/com/vaasudhawale/lifelens/search/HybridSearchEngine.kt)
- Dispatch & Query Modes: [QueryProcessor.kt](file:///P:/New%20project%202/frontend/android/app/src/main/java/com/vaasudhawale/lifelens/search/QueryProcessor.kt), [LocalSearchEngine.kt](file:///P:/New%20project%202/frontend/android/app/src/main/java/com/vaasudhawale/lifelens/search/LocalSearchEngine.kt)

## Fusion Formula
- Combines `KeywordSearchEngine` (BM25/FTS lexical ranks) and `SemanticSearchEngine` (cosine vector ranks) via Reciprocal Rank Fusion (RRF):
  - `RRF_K = 20.0`
  - `LEXICAL_WEIGHT = 1.2`
  - `SEMANTIC_WEIGHT = 1.0`
- Preserves exact/technical keyword precision (e.g. `DAX formulas` ranking `bi_measures.md` first) while recovering semantic and cross-lingual synonyms.
