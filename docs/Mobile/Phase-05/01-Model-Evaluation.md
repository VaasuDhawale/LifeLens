# Phase 05 — Model Evaluation (`intfloat/multilingual-e5-small`)

## Selected Model
- **Model ID:** `intfloat/multilingual-e5-small`
- **Pinned Revision:** `614241f622f53c4eeff9890bdc4f31cfecc418b3`
- **License:** MIT
- **Embedding Dimension:** 384 (`float32`, L2-normalized)
- **Pooling:** Attention-masked mean pooling over `last_hidden_state`
- **Required Prefixes:**
  - Query: `query: `
  - Passage / Document chunk: `passage: `
- **Language Coverage:** 100+ languages including English, Marathi (`गोव्याची सहल`), Hindi (`मशीन लर्निंग के नोट्स`), and Spanish (`aprendizaje automático`).

## Why `multilingual-e5-small`
- Compact footprint suitable for mobile on-device inference when dynamically INT8 quantized (~112.7 MiB).
- Strong multilingual semantic alignment across Latin and Devanagari scripts without requiring separate per-language models.
- Clean ONNX export with standard `input_ids`, `attention_mask`, and `token_type_ids` inputs.
