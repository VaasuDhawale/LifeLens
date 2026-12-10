# Phase 07 — Native PDF Extraction & Scanned Page Detection

## Implementation
- File: [PdfTextExtractor.kt](file:///P:/New%20project%202/frontend/android/app/src/main/java/com/vaasudhawale/lifelens/extraction/PdfTextExtractor.kt)
- Library: `com.tom-roush:pdfbox-android:2.0.27.0` (Apache-2.0).

## Behavior
- Extracts selectable Unicode text page-by-page (`Page 1`, `Page 2`, ...) up to `MAX_PDF_PAGES = 200`.
- Detects encrypted/password-protected PDFs (`PASSWORD_REQUIRED`) without attempting to bypass encryption.
- Detects corrupted PDFs cleanly (`FAILED`).
- Per-page scanned detection: pages with `< 24` usable characters or `>= 25%` `\uFFFD` replacement chars are added to `ocrRequiredSections` so only pages needing OCR are rendered (`renderPageForOcr` at 150 DPI) and passed to `OfflineOcrEngine`.
