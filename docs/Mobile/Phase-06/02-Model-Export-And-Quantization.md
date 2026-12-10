# Phase 06 — Model Export, Quantization & Provisioning

## Export Script
- Script: [export_mobile_clip_model.py](file:///P:/New%20project%202/scripts/export_mobile_clip_model.py)
- Staged Output (gitignored): `tmp/mobile-models/clip-vit-b32-laion2b/`

## Exported Artifacts & Measured Parity vs PyTorch
- **Vision FP32 (`vision_fp32.onnx`):** `351,634,113` bytes (`MIN_COS = 1.000000`)
- **Vision FP16 (`vision_fp16.onnx`):** `176,025,134` bytes (`MIN_COS = 0.999997`), SHA-256 `335b20e17ca6cb8b9055159ca6a931195917f7189ac7de037dbd36a7f4c89061`
- **Vision INT8 (`vision_int8.onnx`):** `88,647,299` bytes (`MIN_COS = 0.919971`)
- **Text FP32 (`text_fp32.onnx`):** `253,968,844` bytes (`MIN_COS = 1.000000`)
- **Text FP16 (`text_fp16.onnx`):** `127,214,267` bytes (`MIN_COS = 0.999999`), SHA-256 `d1c09f0ffacbe2cd0d22f74e04d80a79a4c89c87f17b36393b73244ff0bef1d5`
- **Text INT8 (`text_int8.onnx`):** `64,126,309` bytes (`MIN_COS = 0.872822`; per-channel `QInt8` dropped to `0.3742`)

## Deployment Selection: FP16
- Dynamic INT8 quantization caused significant cosine drift (`0.8728` text, `0.9199` vision) on CLIP's `QuickGELU` / `LayerNorm` attention blocks.
- **FP16** (`convert_float_to_float16(..., keep_io_types=True)`) cuts model storage in half (`~289.2 MiB` combined) while preserving near-exact PyTorch parity (`0.999997` vision, `0.999999` text).
- Provisioned on demand via `ModelManager` (`importVisualModel` ZIP or local staged directory) with SHA-256 verification and Zip Slip / 550 MB guards; not bundled inside the APK.
