# Phase 05 — `ModelManager` and Integrity Verification

## Implementation
- File: [ModelManager.kt](file:///P:/New%20project%202/frontend/android/app/src/main/java/com/vaasudhawale/lifelens/embeddings/ModelManager.kt)

## Responsibilities & Security Controls
- **No Bundle Bloat:** Model weights (`~112.7 MiB` INT8) are not bundled inside the APK assets; they are installed/imported on demand into app-private storage.
- **SHA-256 Verification:** Validates `model_int8.onnx` and `tokenizer.json` against `model_manifest.json` before marking the model ready. Tampered files are rejected.
- **Safe ZIP Import (`importModelZipFromUri`):** Enforces Zip Slip path-traversal checks and a `550 MB` extraction size guard.
- **Lifecycle:** Supports `installFromLocalDirectory`, `importModelZipFromUri`, `removeModel`, and `getInstalledState`.
