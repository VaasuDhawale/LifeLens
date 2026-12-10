# Phase 07 — Offline OCR Engine

## Implementation
- File: [OfflineOcrEngine.kt](file:///P:/New%20project%202/frontend/android/app/src/main/java/com/vaasudhawale/lifelens/ocr/OfflineOcrEngine.kt)
- Engine: **Bundled Google ML Kit Text Recognition v2** (`16.0.1`) — zero cloud APIs, zero runtime Play Services downloads.

## Capabilities
- `MlKitOcrBackend` supports `latin` (`TextRecognition.getClient`) and `devanagari` (`DevanagariTextRecognizerOptions`) with bounded `auto` script fallback.
- `recognizeImageUri` enforces `ImageDecoderCompat` decompression-bomb checks (`MAX_IMAGE_PIXELS = 32M`, `MAX_IMAGE_DIMENSION = 8192`), EXIF orientation correction (without GPS collection), and `MAX_OCR_IMAGE_DIM = 2048` downsampling.
- Scanned PDF OCR is bounded by `MAX_OCR_PAGES_PER_PDF = 25` per pass; remaining pages are tracked as `PARTIALLY_EXTRACTED`.
- Note: ML Kit native JNI runs on physical/emulator Android ARM/x86; Robolectric JVM tests use an injected `OcrBackend` for pipeline/persistence/search verification (`MlKitOcrBackend` real-device accuracy is `NOT TESTED` due to 0 connected devices).
