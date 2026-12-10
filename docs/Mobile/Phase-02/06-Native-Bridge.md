# 06 — Native Capacitor Bridge

**Plugin:** `LifeLensNative` (`frontend/android/app/src/main/java/com/vaasudhawale/lifelens/bridge/LifeLensNativePlugin.kt`)  
**TypeScript Contracts:** `frontend/src/services/platform.ts`

## Implemented Methods
`getPlatformCapabilities`, `pickDocuments`, `pickFolder`, `pickPhotos`, `requestPhotoLibraryAccess`, `listSources`, `scanSource`, `cancelScan`, `listSourceFiles`, `getFileMetadata`, `getThumbnail`, `getPreview`, `refreshPermissions`, `removeSource`, `clearPreviewCache`, `getCacheStatus`.

## Implemented Events
`sourceAdded`, `scanStarted`, `scanProgress`, `scanCompleted`, `scanCancelled`, `scanFailed`, `permissionChanged`.

## Input Validation
- `validateSourceId` enforces `src_` prefix and length <= 64.
- `validateFileId` enforces `fil_` prefix and length <= 64.
- `listSourceFiles` clamps `offset >= 0` and `limit` in `1..500`.
- Raw `content://` URIs and filesystem paths are never accepted from or returned to JavaScript.
