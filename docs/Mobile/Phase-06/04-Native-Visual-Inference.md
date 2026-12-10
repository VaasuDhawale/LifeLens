# Phase 06 — Native Visual Inference Engine

## Implementations
- Engine: [VisualEmbeddingEngine.kt](file:///P:/New%20project%202/frontend/android/app/src/main/java/com/vaasudhawale/lifelens/visual/VisualEmbeddingEngine.kt)
- Tokenizer: [ClipTokenizer.kt](file:///P:/New%20project%202/frontend/android/app/src/main/java/com/vaasudhawale/lifelens/embeddings/ClipTokenizer.kt)
- Model Manager: [ModelManager.kt](file:///P:/New%20project%202/frontend/android/app/src/main/java/com/vaasudhawale/lifelens/embeddings/ModelManager.kt)

## Runtime Configuration
- ONNX Runtime `com.microsoft.onnxruntime:onnxruntime-android:1.20.0` (`CPUExecutionProvider`, `min(4, cores)` intra-op threads, `ALL_OPT`).
- Lazy session initialization for `vision_fp16.onnx` and `text_fp16.onnx` with `releaseUnusedEncoders()` for memory-pressure cleanup.
- Validates finite values, 512-dim output, and L2 normalization.
- Observed JVM parity (`Phase06VisualSearchTest`): `INIT_MS = 661 ms`, `MIN_TEXT_COS = 0.9999995529582192`, `MIN_VISION_COS = 0.9923913333624721`.
