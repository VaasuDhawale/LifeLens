# Phase 07 — Office & Structured Text Extraction

## Implementations
- [OfficeExtractors.kt](file:///P:/New%20project%202/frontend/android/app/src/main/java/com/vaasudhawale/lifelens/extraction/OfficeExtractors.kt): `DocxExtractor`, `PptxExtractor`, `XlsxExtractor`
- [PlainTextExtractor.kt](file:///P:/New%20project%202/frontend/android/app/src/main/java/com/vaasudhawale/lifelens/extraction/PlainTextExtractor.kt): TXT, MD, CSV, JSON, XML, LOG, HTML

## Behavior & Security
- Uses `SafeOoxmlReader` streaming ZIP + `XmlPullParser` (no Apache POI bloat, no macro/formula execution, no external resource loading).
- **DOCX:** Headers, paragraphs, tables, footers with Unicode preservation.
- **PPTX:** Slides in numeric order (`Slide 1`, ...) + speaker notes.
- **XLSX:** Named worksheets, shared strings, inline strings, cell refs (`A1`), cached values, and stored formulas (`[=...]`), capped at `50,000` cells/sheet.
- **Plain/HTML:** UTF-8 / UTF-16LE / UTF-16BE BOM decoding; strips `<script>`/`<style>` and HTML tags without execution.
- **Unsupported:** Legacy binary `.doc`, `.xls`, `.ppt` are marked `UNSUPPORTED`.
