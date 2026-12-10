# Phase 06 — Visual Model Evaluation

## Selected Model
- **Model ID:** `laion/CLIP-ViT-B-32-laion2B-s34B-b79K`
- **Pinned Revision:** `1a25a446712ba5ee05982a381eed697ef9b435cf`
- **License:** MIT (permissive commercial & redistribution license)
- **Embedding Dimension:** 512 (`float32`, L2-normalized)
- **Image Input:** `224x224` RGB (`NCHW`, CLIP mean/std)
- **Text Input:** CLIP BPE (`maxSeqLength = 77`)

## Rejected / Deferred Alternatives
- `apple/MobileCLIP-S0` & `apple/MobileCLIP2-S0`: Licensed under `apple-amlr` (Apple Machine Learning Research Model License), which restricts commercial redistribution compared to MIT/Apache-2.0.
- `google/siglip2-base-patch16-224` (`apache-2.0`): `1.50 GB` FP32 weights + `34.3 MB` 256k SentencePiece tokenizer (~`375+ MB` quantized), heavier than practical for mobile RAM/storage baseline.
- `wkcn/TinyCLIP-ViT-39M-16-Text-19M-YFCC15M` (`mit`): Trained on YFCC15M (older Flickr photos), weaker on modern art styles (anime, manga, digital art, screenshots) compared to LAION-2B.
