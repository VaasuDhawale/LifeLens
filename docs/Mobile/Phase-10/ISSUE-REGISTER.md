# LifeLens AI — Phase 10 Issue Register

| ID | Severity | Component | Description | Status | Verification |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **P1-01** | **P1** | `OfflineCacheManager.kt` | Downloaded offline laptop files were stored as plaintext on app-private disk rather than encrypted at rest. | **FIXED** | Encrypted at rest with Android Keystore AES-256-GCM (`lifelens_offline_cache_key_v1` + JVM fallback for Robolectric) in `.enc` format; `Phase09FederatedAndOfflineTest` + `Phase10SecurityAndAccuracyTest` verify encryption & decryption. |
| **P1-02** | **P1** | `EmbeddingEngine.kt` & `VisualEmbeddingEngine.kt` | Text (`multilingual-e5-small`) and Visual (`CLIP ViT-B/32`) ONNX sessions could remain simultaneously resident in RAM when switching modes. | **FIXED** | Added mutual ONNX session unloading (`invalidateCache()` / `resetCache()`) when initializing the other modality. |
| **P2-01** | **P2** | `MobileShell.tsx` | Relevance threshold & sort controls were only rendered for `keyword` mode instead of `keyword`, `semantic`, `hybrid`, and `visual` modes. | **FIXED** | Enabled relevance threshold & sort bar for all non-exact search modes (`mode !== "exact"`). |
| **P2-02** | **P2** | Python `faiss` SWIG bindings | 3 `DeprecationWarning`s (`SwigPyPacked`, `SwigPyObject`, `swigvarlink`) on Python 3.12 during pytest collection. | **DOCUMENTED** | Upstream `faiss-cpu` SWIG C-extension behavior on Python 3.12; zero functional impact. |
| **P1-03** | **P1** | Physical Android Device | Live end-to-end physical-device TLS, camera/gallery picker, ML Kit OCR, and cross-device streaming verification. | **BLOCKED / NOT TESTED** | `adb.exe devices` reports 0 attached devices/emulators on this host. |
