# 05 — Permission Management

- **Persistable SAF Grants (`PermissionManager.takePersistableReadPermission`):** Calls `contentResolver.takePersistableUriPermission(uri, FLAG_GRANT_READ_URI_PERMISSION)` and verifies against `persistedUriPermissions`, falling back honestly to `PermissionStatus.TEMPORARY` when providers do not support persistence.
- **Android Version-Aware Photo Permissions:**
  - Android 14+ (API 34+): `READ_MEDIA_IMAGES` (`granted`) and `READ_MEDIA_VISUAL_USER_SELECTED` (`partial`).
  - Android 13 (API 33): `READ_MEDIA_IMAGES`.
  - Android 12 and below (API <= 32): `READ_EXTERNAL_STORAGE` (`maxSdkVersion="32"`).
- **Revocation & Cleanup:**
  - `refreshPermissions` re-verifies every source (`canReadUri` + `persistedUriPermissions`) and emits `permissionChanged`.
  - `removeSource` releases persistable URI permissions ONLY when `SourceRegistry.hasOtherSourceForUri` is `false`, and never deletes original user files.
