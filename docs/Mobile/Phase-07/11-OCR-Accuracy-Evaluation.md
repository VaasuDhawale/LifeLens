# Phase 07 — OCR & Extraction Accuracy Evaluation

## Scope & Honest Distinction
- **JVM / Robolectric Unit Tests (`Phase07DocumentAndOcrTest`):** Verified PDF (`pdfbox-android`), DOCX, PPTX, XLSX, HTML, incremental caching, Marathi/Hindi/English language detection, and Exact/Keyword/Hybrid retrieval with `OcrBackend` test double (`100%` extraction & retrieval pass on synthetic fixtures).
- **Real ML Kit Device OCR (`MlKitOcrBackend`):** Bundled inside APK (`text-recognition:16.0.1`, `text-recognition-devanagari:16.0.1`), **NOT TESTED** on physical Android hardware / emulator (`adb.exe devices` returned 0 devices), so real-camera CER/WER is `NOT TESTED`.
