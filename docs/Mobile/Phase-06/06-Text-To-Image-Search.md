# Phase 06 — Offline Text-to-Image Search

## Implementation
- Engine: [VisualSearchEngine.kt](file:///P:/New%20project%202/frontend/android/app/src/main/java/com/vaasudhawale/lifelens/search/VisualSearchEngine.kt) (`searchByText`)

## Behavior
- Encodes natural-language queries via `ClipTokenizer` + `text_fp16.onnx`.
- Retrieves nearest authorized image vectors from `SqliteEmbeddingStore` filtered by `DEFAULT_VISUAL_THRESHOLD = 0.21` (calibrated for CLIP cosine band, not a probability) and `candidateFilesById` (accessible images in granted sources only).
- Verified on randomized-filename images (`IMG_0001.png`, `83729.png`, `abc_91.png`, `photo_39.png`) with zero filename overlap: `VIS_MRR = 1.0`.
