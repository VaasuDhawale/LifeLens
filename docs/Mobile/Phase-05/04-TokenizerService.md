# Phase 05 — Pure-Kotlin `TokenizerService`

## Implementation
- File: [TokenizerService.kt](file:///P:/New%20project%202/frontend/android/app/src/main/java/com/vaasudhawale/lifelens/embeddings/TokenizerService.kt)

## Design
- Pure-Kotlin SentencePiece Unigram (Viterbi) tokenizer parsing HuggingFace `tokenizer.json` directly on Android without JNI/C++ tokenizer dependencies.
- Handles `<s>`, `</s>`, `<unk>`, `<pad>`, NFKC/whitespace normalization (`\u2581`), and sequence truncation/padding for `input_ids` and `attention_mask`.
- Verified end-to-end against PyTorch reference vectors in `Phase05SemanticAndHybridTest.onnxEngineAndTokenizer_matchPyTorchReferenceVectors` (`MIN_COSINE_VS_PYTORCH = 0.99369981712606`).
