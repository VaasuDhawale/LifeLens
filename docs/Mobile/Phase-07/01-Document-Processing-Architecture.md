# Phase 07 — Document Processing Architecture

## Components
- [ExtractionContracts.kt](file:///P:/New%20project%202/frontend/android/app/src/main/java/com/vaasudhawale/lifelens/extraction/ExtractionContracts.kt): `ExtractionProcessStatus` (`NOT_PROCESSED`, `QUEUED`, `EXTRACTING`, `OCR_REQUIRED`, `OCR_PROCESSING`, `PARTIALLY_EXTRACTED`, `COMPLETED`, `PASSWORD_REQUIRED`, `UNSUPPORTED`, `FAILED`, `CANCELLED`, `PERMISSION_REVOKED`), `ExtractedSection`, `DocumentExtractionResult`, and `SafeOoxmlReader`.
- [DocumentExtractionPipeline.kt](file:///P:/New%20project%202/frontend/android/app/src/main/java/com/vaasudhawale/lifelens/extraction/DocumentExtractionPipeline.kt): Unified extraction + OCR orchestration, chunking, Room persistence, lexical index updates, and WorkManager `ExtractionWorker`.
