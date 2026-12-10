# Phase 07 — Performance Benchmarks (JVM / Robolectric Host)

> Physical Android device / emulator benchmarks are `NOT TESTED` (`adb.exe devices` empty). Measurements below are from `:app:testDebugUnitTest` (`Phase07DocumentAndOcrTest`) on Windows JVM.

- **Initial Extraction + Chunking + Lexical + OCR Pipeline (`EXTRACT_3FILES_MS`, DOCX + XLSX + PNG):** `194 ms`
- **Cached Reuse Pass (`REUSE_3FILES_MS`, 0 OCR calls):** `15 ms` (~12.9x faster than initial extraction)
- **Combined Exact + Marathi Keyword + English Keyword + Hybrid Search (`SEARCH_MS`):** `95 ms`
- **APK Size Impact (Bundled ML Kit Latin + Devanagari + Language ID + PDFBox Android):**
  - Phase 06 APK: `82,320,604` bytes
  - Phase 07 APK: `136,451,715` bytes (`+54,131,111` bytes / `+51.6 MiB` for bundled offline OCR & PDFBox resources)
