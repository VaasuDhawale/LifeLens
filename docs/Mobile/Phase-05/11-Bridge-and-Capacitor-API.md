# Phase 05 — Kotlin Bridge & Capacitor API

## Implementations
- Native Plugin: [LifeLensNativePlugin.kt](file:///P:/New%20project%202/frontend/android/app/src/main/java/com/vaasudhawale/lifelens/bridge/LifeLensNativePlugin.kt)
- TypeScript Platform Bridge: [platform.ts](file:///P:/New%20project%202/frontend/src/services/platform.ts)

## Exposed Methods
- `getModelStatus`: Returns installed state, model ID/revision, dimension, size, and SHA-256 verification state.
- `importModel`: Imports and SHA-256 verifies a model package ZIP via SAF URI or local staged path.
- `removeModel`: Deletes installed model files and clears active `EmbeddingEngine` session.
- `startEmbeddingIndexing` / `cancelEmbeddingIndexing`: Enqueues/cancels `EmbeddingWorker` (`WorkManager`) jobs.
- `getVectorIndexStatistics`: Reports stored vector counts and indexed content coverage.
- `searchSemantic` / `searchHybrid`: Executes on-device semantic or hybrid RRF search with threshold and source filtering.
- `getSearchCapabilities`: Dynamically reports whether `semantic` and `hybrid` modes are ready based on `ModelManager.getInstalledState`.
