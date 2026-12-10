# 04 — Secure Offline Cache

- **Schema:** Room `version = 4` via non-destructive `MIGRATION_3_4` (`OfflineCachedFileEntity`, `OfflineCacheDao`).
- **Manager:** `OfflineCacheManager` (`frontend/android/app/src/main/java/com/vaasudhawale/lifelens/offline/OfflineCacheManager.kt`).
- **Flow:** Explicit user action (`Keep Available Offline`) -> checks `files:download` scope -> fetches `/metadata` -> checks quota (`250 MiB` default, configurable `10 MiB–4 GiB`) and device `usableSpace` -> streams HTTPS download to `.tmp/*.part` -> verifies SHA-256 against `X-Content-SHA256` / metadata `sha256` -> moves to app-private `filesDir/offline_cache/<deviceId>/` -> registers `SourceEntity`, `ContentEntity`, `FileEntity` -> runs `DocumentExtractionPipeline`, `EmbeddingPipeline`, and `VisualEmbeddingPipeline` (images).
- **Security & Limitations:** Filename sanitization strips traversal (`..`); previews are returned via bounded base64 `data:` URLs only when `authorizationState == "AUTHORIZED"`; removing an offline copy never deletes the original laptop file. A disconnected phone cannot receive immediate laptop-side revocation until reconnected.
