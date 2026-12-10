# Phase 05 — ONNX `EmbeddingEngine`

## Implementation
- File: [EmbeddingEngine.kt](file:///P:/New%20project%202/frontend/android/app/src/main/java/com/vaasudhawale/lifelens/embeddings/EmbeddingEngine.kt)
- Runtime: `com.microsoft.onnxruntime:onnxruntime-android:1.20.0` (`testImplementation "com.microsoft.onnxruntime:onnxruntime:1.20.0"`).

## Behavior
- Reuses a single `OrtEnvironment` / `OrtSession` configured with `min(4, availableProcessors)` intra-op threads.
- Applies E5 asymmetric prefixes (`embedQuery` prepends `query: `; `embedPassages` prepends `passage: `).
- Computes attention-masked mean pooling over `last_hidden_state` followed by L2 normalization to produce 384-dim unit vectors.
- Observed cold init time in JVM unit test: `INIT_MS = 798 ms`.
