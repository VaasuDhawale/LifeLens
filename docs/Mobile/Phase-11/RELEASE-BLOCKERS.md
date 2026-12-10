# LifeLens AI — Phase 11 Release Blockers

| ID | Blocker | Status | Impact | Required Action |
| :--- | :--- | :--- | :--- | :--- |
| **RB-01** | **Authorized Production Signing Keystore** | **READY FOR LOCAL USER EXECUTION** | Cannot sign inside AI session because signing passwords must be entered privately by the user via local prompt. | Run `.\scripts\sign-release-apk.ps1` locally to create `%USERPROFILE%\.lifelens-signing\lifelens-release.jks` (masked prompt) and output `release\android\LifeLens-AI-1.0.0-release.apk`. |
| **RB-02** | **Physical Android Device Verification** | **NOT TESTED** | Live on-device ONNX inference, ML Kit OCR, SAF/Photo Picker permissions, Keystore AES-256-GCM encryption, and private HTTPS TLS streaming have not been executed on physical hardware (`adb devices -l` = 0 devices). | Connect an authorized Android device and complete [06-Real-Device-Testing-Guide.md](../Phase-10/06-Real-Device-Testing-Guide.md). |
| **RB-03** | **Offline ONNX Model Provisioning Packages** | **PARTIAL** | Base APK remains ~136 MB without bundling ~270 MB of raw ONNX weights; users must provision compatible text/visual ONNX model packages via `Settings` or a separate model zip. | Package or transfer the verified `multilingual-e5-small` + `CLIP ViT-B/32` ONNX model zips onto the device. |
