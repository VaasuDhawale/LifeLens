# Phase 05 — ONNX Export and Dynamic INT8 Quantization

## Export Script
- Script: [export_mobile_e5_model.py](file:///P:/New%20project%202/scripts/export_mobile_e5_model.py)
- Staged output directory (gitignored): `tmp/mobile-models/multilingual-e5-small/`

## Exported Artifacts & Observed Parity
- `model_fp32.onnx`: `470,335,041` bytes (`FP32_MIN_COSINE = 1.000000` vs PyTorch reference)
- `model_int8.onnx`: `118,218,142` bytes (`INT8_MIN_COSINE = 0.993355` vs PyTorch reference)
- `INT8_SHA256`: `45c4068233c083b68b190ed902d2ffde1965227221bb345bbfa5531373c26c2e`
- `tokenizer.json`: HuggingFace SentencePiece Unigram tokenizer artifact
- `model_manifest.json`: Integrity manifest containing SHA-256 digests, vector dimension (`384`), prefixes, and quantization metadata
- `reference_vectors.json`: Reference PyTorch embeddings used by Android JVM unit tests (`Phase05SemanticAndHybridTest`) to verify Kotlin `TokenizerService` + `EmbeddingEngine` parity (`MIN_COSINE_VS_PYTORCH = 0.99369981712606`).
