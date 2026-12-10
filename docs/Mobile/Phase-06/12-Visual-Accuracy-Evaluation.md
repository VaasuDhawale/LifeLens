# Phase 06 — Visual Accuracy Evaluation

## Evaluation Setup (`Phase06VisualSearchTest`)
- Randomized filenames with zero category words (`IMG_0001.png`, `83729.png`, `abc_91.png`, `photo_39.png`, `scan_77.png`, `dup_88.png`) plus revoked-source negative (`revoked_secret.png`).
- Filename-only baseline on these randomized filenames yields `MRR = 0.0`.
- Pixel-only ONNX visual retrieval (`vision_fp16.onnx` + `text_fp16.onnx`):
  - **Text-to-Image `VIS_MRR`:** `1.0` (`"a red sports car"`, `"mountain landscape"`, `"pencil drawing"`, `"screenshot of a programming editor"` all ranked #1)
  - **Image-to-Image:** Correctly identified `dup_88.png` as `EXACT_DUPLICATE` of `IMG_0001.png` (`fileId = fil_car`) while excluding `revoked_secret.png`.
  - **Multimodal Hybrid:** `"DAX formulas"` ranked `bi_measures.md` #1 ahead of all images.
