# 02 — Cross-Device Ranking

- **Service:** `FederatedRankingService` (`frontend/android/app/src/main/java/com/vaasudhawale/lifelens/federated/FederatedRankingService.kt`)
- **Rule:** Never directly compare or sum incompatible raw scores (Phone `multilingual-e5-small` cosine, Laptop `all-MiniLM-L6-v2` cosine, BM25, CLIP cosine).
- **Mode Eligibility Pre-Filtering:**
  - `EXACT`: Requires `filenameMatch || phraseMatch`. Semantic-only and visual-only candidates are excluded.
  - `KEYWORD`: Requires lexical evidence (`occurrenceCount > 0 || matchedKeywords.isNotEmpty() || filenameMatch`).
  - `SEMANTIC`: Requires semantic similarity within each provider's compatible vector space.
  - `VISUAL`: Requires image-content embedding evidence (`visualSimilarity != null` or `matchSources` contains `visual`).
  - `HYBRID`: Combines eligible provider streams via Reciprocal Rank Fusion (`1 / (60 + rank)`) with deterministic tie-breaking (`fusedScore desc, rawProviderScore desc, fileName asc, compositeId asc`).
