# Phase 05 — Security, Privacy & Model Integrity

## Controls Verified
1. **100% Offline Execution:** Zero network calls during tokenization, ONNX inference, embedding storage, or semantic/hybrid search.
2. **Model Integrity & Tamper Rejection:** `ModelManager` verifies SHA-256 digests of `model_int8.onnx` and `tokenizer.json` against `model_manifest.json`; tampered model files are rejected (`Phase05SemanticAndHybridTest`).
3. **Zip Slip & Size Guard:** `importModelZipFromUri` rejects path traversal (`../`) entries and enforces a `550 MB` extraction cap.
4. **Authorized-Source Enforcement:** Both `SemanticSearchEngine` and `HybridSearchEngine` filter against `candidateFilesById` (accessible files in granted sources); revoked files (`src_rev` / `fil_rev`) never appear in semantic or hybrid results even if already embedded.
5. **Zero Desktop Impact:** Desktop backend/FAISS/SentenceTransformers/OpenCLIP pipelines remain untouched (`43/43` backend tests passing).
