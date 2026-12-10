# Phase 07 — Mobile UI & Kotlin Bridge Integration

## Bridge Operations ([LifeLensNativePlugin.kt](file:///P:/New%20project%202/frontend/android/app/src/main/java/com/vaasudhawale/lifelens/bridge/LifeLensNativePlugin.kt))
- `getExtractionCapabilities`, `getSupportedDocumentFormats`, `getOcrCapabilities`, `getOcrModelStatus`
- `startDocumentExtraction`, `startOcrIndexing`, `cancelExtraction`, `retryFailedExtraction`
- `getExtractionStatistics`, `getExtractedText`, `getDocumentPageText`

## Mobile UI ([platform.ts](file:///P:/New%20project%202/frontend/src/services/platform.ts), [MobileShell.tsx](file:///P:/New%20project%202/frontend/src/components/MobileShell.tsx))
- **Photos Tab:** Added `Run OCR` action respecting selected OCR script hint.
- **Settings Tab:** Added **Offline OCR & Document Processing** section showing extracted document count, OCR-indexed image count, pending/failed counts, bundled ML Kit Latin & Devanagari engines, OCR script selector (`auto`, `latin`, `devanagari`), `Extract Documents`, and `Run Full OCR`.
