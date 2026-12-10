# 03 — AI Model, OCR & Multilingual Validation

- **Android Text Embeddings:** `intfloat/multilingual-e5-small` (ONNX Runtime CPU, `query: ` / `passage: ` prefixes, 384-d L2-normalized). Mutual unloading with Visual model implemented (`P1-02`).
- **Android Visual Embeddings:** CLIP `ViT-B/32` (ONNX Runtime CPU, 512-d L2-normalized). Verified English visual retrieval (`Phase06VisualSearchTest`); non-Latin visual queries remain explicitly flagged unsupported.
- **OCR & Extraction:** `pdfbox-android:2.0.27.0`, ML Kit `text-recognition:16.0.1`, `text-recognition-devanagari:16.0.1`, `language-id:17.0.6`.
- **Offline Provisioning Note:** The debug APK ships the UI, native engines, and ML Kit dependencies; ONNX text and visual model packages are provisioned via `Settings → On-Device AI Model` / `Visual AI Model` (`importModel` / `importVisualModel`) rather than bloating the base APK.
