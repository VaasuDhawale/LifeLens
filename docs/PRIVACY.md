# LifeLens AI — Privacy & Data Protection

1. **What Stays on Your Phone:** Phone documents, photos, SAF/Photo Picker URIs, extracted text, OCR records, Room metadata, and local ONNX embeddings stay on your Android device. `Phone` scope search never transmits queries or files to the laptop.
2. **What Stays on Your Laptop:** Desktop files, FAISS indexes, and unshared folders remain on Windows. Only folders explicitly added to `SharedSourceRegistry` are reachable when `ENABLE_REMOTE_ACCESS=true`.
3. **Cross-Device Requests:** `Laptop` and `All Files` searches send only your search query and filters over authenticated private HTTPS (`Bearer` token stored in Android Keystore AES-256-GCM). Remote similar-image search requires explicit user consent before uploading a reference image.
4. **Offline Cached Files & Revocation:** Files saved via `Keep Available Offline` are verified by SHA-256 and encrypted at rest in app-private storage with Android Keystore AES-256-GCM. Note: a disconnected phone cannot receive immediate laptop-side revocation until reconnected; once `401`/`403` is observed, cached copies transition to `ACCESS_REVOKED`, previews are blocked, and sync purges them when enabled. Removing an offline copy never deletes the original laptop file.
5. **No External Cloud / Telemetry:** LifeLens uses zero external cloud search APIs and zero analytics/telemetry SDKs.
