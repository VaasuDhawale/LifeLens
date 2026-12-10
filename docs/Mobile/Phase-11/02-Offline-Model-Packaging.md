# 02 — Offline Model Packaging

- **Strategy:** Option B (Base APK + verified offline model zip packages in `release/android/`) keeps the base APK at ~134.4 MB while enabling 100% offline import via `Settings`.
- **Text Package:** `release/android/LifeLens-AI-1.0.0-text-model-e5-small-int8.zip` (`83,876,256` bytes, SHA-256 `F67E9A653369BEEA366F9CA0A2C36678856FC161475522B544184BF8B7ED49BD`) — `intfloat/multilingual-e5-small` QUInt8 ONNX + `tokenizer.json` + `model_manifest.json` (MIT).
- **Visual Package:** `release/android/LifeLens-AI-1.0.0-visual-model-clip-vit-b32-fp16.zip` (`280,295,280` bytes, SHA-256 `00ABB5532BA532953CC86CF2332AFA91CAF7BA25C0C7821B717644FE40550A64`) — `laion/CLIP-ViT-B-32-laion2B-s34B-b79K` FP16 vision/text ONNX + `tokenizer.json` + `preprocessor_config.json` + `visual_model_manifest.json` (MIT).
