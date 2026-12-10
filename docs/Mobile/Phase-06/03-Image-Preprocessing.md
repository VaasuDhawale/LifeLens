# Phase 06 — Native Image Preprocessing Engine

## Implementation
- File: [ImagePreprocessor.kt](file:///P:/New%20project%202/frontend/android/app/src/main/java/com/vaasudhawale/lifelens/visual/ImagePreprocessor.kt)
- Reuses [ImageDecoderCompat.kt](file:///P:/New%20project%202/frontend/android/app/src/main/java/com/vaasudhawale/lifelens/media/ImageDecoderCompat.kt)

## Behavior & Safety
- Supports JPEG, PNG, WEBP, BMP, HEIC/HEIF, and GIF (representative frame 0 via `BitmapFactory`).
- Distinguishes `PreprocessResult.UnsupportedFormat` from `PreprocessResult.Failure` (corrupted stream / oversized bounds).
- Enforces `MAX_IMAGE_PIXELS = 32_000_000L` and `MAX_IMAGE_DIMENSION = 8_192` to block decompression bombs.
- Reads only `ExifInterface.TAG_ORIENTATION` (never GPS/location tags) and applies rotation/flip transforms.
- Performs shortest-edge resize to `224` + center crop `224x224` + direct alpha-over-white compositing + CLIP mean/std normalization into `NCHW` `FloatArray(3 * 224 * 224)`.
