# Phase 06 — Mobile UI & Kotlin Bridge Integration

## Implementations
- Native Bridge: [LifeLensNativePlugin.kt](file:///P:/New%20project%202/frontend/android/app/src/main/java/com/vaasudhawale/lifelens/bridge/LifeLensNativePlugin.kt)
- TypeScript Bridge: [platform.ts](file:///P:/New%20project%202/frontend/src/services/platform.ts)
- Mobile UI: [MobileShell.tsx](file:///P:/New%20project%202/frontend/src/components/MobileShell.tsx)

## Exposed Bridge Operations
- `getVisualModelStatus`, `getVisualModelCapabilities`, `importVisualModel`, `removeVisualModel`
- `startVisualIndexing`, `cancelVisualIndexing`, `retryFailedVisualIndexing`, `getVisualIndexStatistics`
- `searchVisualText`, `searchSimilarImages` (indexed `fileId` or `ACTION_OPEN_DOCUMENT` picker)

## Mobile UI Updates
- **Search Tab:** Enables `Visual` mode when visual model is installed, adds `Search by Photo` button, renders non-Latin visual notices, and adds `Find Similar` on image results.
- **Photos Tab:** Displays AI-indexed / pending / failed photo counts plus `Index Photos` / `Retry Failed` controls.
- **Settings Tab:** Displays On-Device Visual AI Model status, dimension, quantization, runtime, storage usage, vector counts, and import/index/remove actions.
