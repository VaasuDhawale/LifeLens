# 04 — Photo Library Integration

- **Option A — Select Photos (`pickPhotos`):** Uses `ActivityResultContracts.PickMultipleVisualMedia(50)` / `PickVisualMedia` restricted to `ImageOnly`. Requires zero gallery storage permissions.
- **Option B — Connect Photo Library (`requestPhotoLibraryAccess` + `PhotoLibraryScanner.scanMediaStoreImages`):**
  - Queries `MediaStore.Images.Media.EXTERNAL_CONTENT_URI` sorted by `DATE_MODIFIED DESC`.
  - Extracts `_ID`, `DISPLAY_NAME`, `MIME_TYPE`, `SIZE`, `DATE_MODIFIED`, `WIDTH`, `HEIGHT`, `ORIENTATION`, and `BUCKET_DISPLAY_NAME` (album).
  - **Privacy:** Explicitly excludes EXIF GPS (`LATITUDE` / `LONGITUDE`) columns.
- **Mobile Photos Tab (`MobileShell.tsx`):** Displays a 3-column lazy-loaded thumbnail grid (`getThumbnail`), multi-select counter, full-image preview modal (`getPreview`), permission status badge (`granted` / `partial` / `denied`), and `Refresh`.
