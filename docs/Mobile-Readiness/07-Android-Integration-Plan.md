# 07 — Android Integration Plan

## Target Architecture (No Python Bundled in APK)
The Android application will run **two independent search paths** unified behind a shared UI contract (`frontend/src/services/searchProviders.ts`):

1. **Phone-Local Offline Search (`AndroidLocalSearchProvider`)**
   - **Runtime:** Kotlin + ONNX Runtime Mobile (or LiteRT) — zero dependency on the laptop backend.
   - **Storage:** Android Room / SQLite for file metadata, SHA-256 content hashes, extracted text/chunks, and FTS5 for Exact/Keyword lexical search; local quantized float32/int8 vector store (or HNSW/flat cosine scan in JNI/Kotlin) for Semantic & Visual search.
   - **Models:**
     - Text: `all-MiniLM-L6-v2` (INT8 ONNX, 384-dim) or `multilingual-e5-small` (INT8 ONNX, 384-dim) for multilingual queries.
     - Visual: Quantized CLIP/MobileCLIP `ViT-B-32` image + text encoders (512-dim).
   - **Permissions & Ingestion:** Android Scoped Storage / MediaStore (`READ_MEDIA_IMAGES`, Storage Access Framework folder picker), Android `PdfRenderer` + ML Kit Text Recognition (on-device OCR), WorkManager background incremental indexing.

2. **Laptop-Remote Search (`LaptopRemoteSearchProvider`)**
   - **Protocol:** Authenticated HTTPS over private LAN / WireGuard / Tailscale to `/api/v1/remote/search` and `/api/v1/remote/files/{file_id}/preview`.
   - **Security:** Paired via short-lived 6-digit challenge, token stored in Android EncryptedSharedPreferences / Keystore, read-only access with opaque `file_id`s.

## Shared Search Contract (`frontend/src/services/searchProviders.ts`)
- `SharedSearchQuery`: `query`, `mode` (`exact | keyword | hybrid | semantic | visual_text | visual_image`), `limit`, `threshold`, `fileTypes`.
- `SharedSearchResult`: `fileId`, `fileName`, `fileType`, `sourceDevice` (`desktop | laptop | android`), `snippet`, `evidence`, `preview`, `ranking`.
- `ProviderCapabilityStatus`: `available`, `offlineCapable`, `readOnly`, per-mode capability flags, `indexedFiles`.
