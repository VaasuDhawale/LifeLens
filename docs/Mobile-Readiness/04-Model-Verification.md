# 04 — AI Model Verification

## Active Local Models (Verified in `database/faiss` and `app/config.py`)

| Role | Configured Model | Revision / Pretrained | Embedding Dim | Active Index Vectors |
| --- | --- | --- | --- | --- |
| **Text Semantic** | `sentence-transformers/all-MiniLM-L6-v2` | Local HF cache (`sbert:sentence-transformers/all-MiniLM-L6-v2`) | **384** | 35 vectors (15 files) |
| **Visual (Text & Image)** | `OpenCLIP ViT-B-32` | `laion2b_s34b_b79k` (`openclip:ViT-B-32:laion2b_s34b_b79k`) | **512** | 7 vectors (3 image files) |
| **Optional Multilingual** | `intfloat/multilingual-e5-small` (isolated) | Local staged cache with `query:` / `passage:` prefixes | **384** | Separate `INDEX_DIR` required |

## Compatibility & Migration Notes
- **Index Preservation:** `FAISSVectorDB` enforces `model_id` checks on `.snapshot.npz` loads (`_validate_model_id`). Existing MiniLM and OpenCLIP indexes were preserved untouched.
- **Offline Loading:** `allow_download=False` is enforced by default for both SBERT (`local_files_only=True`, `trust_remote_code=False`) and OpenCLIP (`_resolve_pretrained` local cache lookup).
- **Android Target Compatibility:**
  - Full PyTorch + SentenceTransformers + OpenCLIP (~1.5–2 GB runtime) must **not** be bundled in the Android APK.
  - For Android-local offline search, export quantized ONNX / TFLite / LiteRT models (e.g., `all-MiniLM-L6-v2` INT8 ONNX ~23 MB or `multilingual-e5-small` INT8 ONNX, plus MobileCLIP / ViT-B-32 quantized vision+text encoders) with matching 384-dim / 512-dim normalized float32 vectors.
