# Phase 07 — OCR Language Models

## Bundled Offline Models (Inside APK)
- `com.google.mlkit:text-recognition:16.0.1` (`latin`: `en`, `fr`, `de`, `es`, `pt`, `it`)
- `com.google.mlkit:text-recognition-devanagari:16.0.1` (`devanagari`: `mr`, `hi`, `sa`)
- `com.google.mlkit:language-id:17.0.6` (bundled offline language identification)

## Model Status Exposure
- `OfflineOcrEngine.getInstalledModels()` and `LifeLensNativePlugin.getOcrModelStatus()` report bundled offline availability, script, version (`16.0.1`), and supported languages to the Settings UI.
