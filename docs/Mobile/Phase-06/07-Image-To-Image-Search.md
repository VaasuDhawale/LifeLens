# Phase 06 — Offline Image-to-Image Search

## Implementation
- Engine: [VisualSearchEngine.kt](file:///P:/New%20project%202/frontend/android/app/src/main/java/com/vaasudhawale/lifelens/search/VisualSearchEngine.kt) (`searchSimilarByUri`, `searchSimilarByIndexedFile`, `searchSimilarByBitmap`)

## Behavior
- Accepts either an existing indexed `fileId` or a reference image picked via Android `ACTION_OPEN_DOCUMENT` (without permanently adding the query image to the library).
- Distinguishes:
  - `EXACT_DUPLICATE`: matching SHA-256 `contentHash`
  - `NEAR_DUPLICATE`: cosine similarity >= `0.97` with different hash
  - `VISUAL_SIMILARITY`: cosine similarity >= threshold (`0.65` default)
- Revalidates source permissions before returning any candidate.
