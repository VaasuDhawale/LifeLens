# Phase 07 — Security & Privacy Review

## Verified Protections
- **ZIP Bomb & Path Traversal (`SafeOoxmlReader`):** Rejects `../` paths (`SecurityException`), caps entries at `2,000`, per-entry size at `16 MiB`, and total uncompressed size at `80 MiB` (`Phase07DocumentAndOcrTest` verified).
- **XXE & Entity Expansion:** `XmlPullParserFactory` disables `FEATURE_PROCESS_DOCDECL` and external general/parameter entities.
- **No Macro / Formula / Script Execution:** DOCX/PPTX/XLSX parsers extract text/cached values/formula strings only; HTML parser strips `<script>`/`<style>` tags.
- **PDF Safety:** Encrypted PDFs return `PASSWORD_REQUIRED` without bypass; corrupted PDFs return `FAILED`; page cap `MAX_PDF_PAGES = 200`, OCR cap `MAX_OCR_PAGES_PER_PDF = 25`.
- **Image OCR Safety:** `ImageDecoderCompat` blocks decompression bombs (`> 32M` px or `> 8192` px); `ExifInterface` reads only `TAG_ORIENTATION` (no GPS).
- **Bridge & Source Authorization:** `getExtractedText` and `getDocumentPageText` validate `fil_` IDs and reject revoked/denied sources (`PERMISSION_REVOKED`).
