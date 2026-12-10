# Phase 06 — Security & Privacy Review

## Verified Protections
1. **100% Offline Inference:** Zero network calls during image preprocessing, tokenization, ONNX inference, or vector search.
2. **SHA-256 Model Integrity & Tamper Rejection:** `ModelManager` verifies `vision_fp16.onnx`, `text_fp16.onnx`, `tokenizer.json`, and `preprocessor_config.json` against `visual_model_manifest.json`; tampered weights are rejected (`CHECKSUM_MISMATCH`).
3. **Zip Slip & Size Guard:** `importVisualModelZipFromUri` blocks path traversal (`../`) and enforces a `550 MB` extraction cap.
4. **Decompression Bomb & Resource Bounds:** `ImageDecoderCompat.isSafeDimensions` blocks images > `32,000,000` pixels or > `8,192` px per dimension (`20,000 x 20,000` rejected in tests).
5. **EXIF Privacy:** `ImagePreprocessor` reads only `ExifInterface.TAG_ORIENTATION` and never collects GPS/location tags.
6. **Authorized-Source Enforcement:** Both `VisualEmbeddingPipeline` and `VisualSearchEngine` filter strictly by `granted` + `available` sources and `accessible` files (`revoked_secret.png` never indexed or returned).
7. **Zero Vector Mixing:** Phase 05 (`text`, `384`-dim) and Phase 06 (`visual`, `512`-dim) vectors are strictly isolated by `modelId`, `modelRevision`, and `modality`.
