# Phase 06 — Performance Benchmarks (JVM / Robolectric Host)

> Note: Physical Android device / emulator benchmarks are `NOT TESTED` (`adb.exe devices` returned 0 connected devices). Measurements below are from JVM + ONNX Runtime 1.20.0 CPU execution on Windows host.

- **Visual Engine Cold Init (`INIT_MS`):** `661 ms`
- **Incremental Indexing (`INDEX_MS`, 5 unique images + 1 duplicate reuse):** `1,678 ms`
- **Text-to-Image Visual Search P50 (`VIS_P50_MS`):** `672 ms`
- **Multimodal Hybrid Search (`HYB_MS`):** `674 ms`
- **Model Storage (FP16 package):**
  - `vision_fp16.onnx`: `176,025,134` bytes (`~167.9 MiB`)
  - `text_fp16.onnx`: `127,214,267` bytes (`~121.3 MiB`)
  - `tokenizer.json`: `3,642,073` bytes (`~3.47 MiB`)
  - `preprocessor_config.json` + `visual_model_manifest.json`: `1,308` bytes
- **Previous Phase Regression Benchmarks (same Gradle run):**
  - Phase 03 (`Phase03DatabaseAndIndexingTest`): `6` passed (`4.388s`)
  - Phase 04 (`Phase04SearchEngineTest`): `6` passed (`2.959s`)
  - Phase 05 (`Phase05SemanticAndHybridTest`): `3` passed (`5.491s`)
