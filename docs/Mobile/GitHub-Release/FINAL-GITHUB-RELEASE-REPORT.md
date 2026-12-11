# LifeLens AI — GitHub Android Beta Release Report

**Repository:** `https://github.com/VaasuDhawale/LifeLens` (`public`, `main`)  
**Release Tag (Prepared):** `v1.0.0-beta` (**Draft Pre-Release**)  
**Status:** **LOCAL ARTIFACTS VERIFIED & READY FOR DRAFT UPLOAD** (GitHub CLI `gh` is not installed on this host and no GitHub token is stored; repo is `public` so Draft pre-release upload requires your local token + approval before publishing).

---

## 1. Prepared Release Assets (`P:\New project 2\release\android\`)

| Asset | Size (Bytes) | SHA-256 | License / Signing |
| :--- | ---: | :--- | :--- |
| `LifeLens-AI-1.0.0-beta.apk` | `136,432,009` | `3BF82118993898C0F68B5FB283881AED18192876FC3F042C036FCCFAF21FBD83` | Debug-signed (`v2`, `CN=Android Debug`, `versionCode 2`, `versionName 1.0.0`, `minSdk 24`, `targetSdk 35`) |
| `LifeLens-AI-1.0.0-text-model-e5-small-int8.zip` | `83,876,256` | `F67E9A653369BEEA366F9CA0A2C36678856FC161475522B544184BF8B7ED49BD` | MIT (`intfloat/multilingual-e5-small`) |
| `LifeLens-AI-1.0.0-visual-model-clip-vit-b32-fp16.zip` | `280,295,280` | `00ABB5532BA532953CC86CF2332AFA91CAF7BA25C0C7821B717644FE40550A64` | MIT (`laion/CLIP-ViT-B-32-laion2B-s34B-b79K`) |
| `SHA256SUMS.txt` | — | Verified locally | Checksums for all 6 assets |
| `INSTALLATION-GUIDE.md` | `2,360` | Updated for direct mobile install | 14-step no-USB mobile guide |
| `RELEASE-NOTES.md` | `928` | Updated for `v1.0.0-beta` | Discloses pending physical-device test |

- **Combined Download Size:** `500,603,545` bytes (~477.4 MB / ~500 MB decimal; ~1 GB recommended free storage after import & indexing).

## 2. How to Create & Publish the GitHub Draft Pre-Release
1. Run `.\scripts\publish-github-release.ps1` locally from `P:\New project 2` (prompts privately via `Read-Host -AsSecureString` for a GitHub PAT with `repo` scope and uploads all 6 assets as a **Draft** pre-release `v1.0.0-beta`), **or** upload the 6 files from `P:\New project 2\release\android\` via `https://github.com/VaasuDhawale/LifeLens/releases/new` (tag `v1.0.0-beta`, check **Set as a pre-release**, save as **Draft**).
2. Review the Draft release on GitHub and click **Publish release** when ready to make downloads public.
3. Once published, direct download URLs will be:
   - Release page: `https://github.com/VaasuDhawale/LifeLens/releases/tag/v1.0.0-beta`
   - APK: `https://github.com/VaasuDhawale/LifeLens/releases/download/v1.0.0-beta/LifeLens-AI-1.0.0-beta.apk`
   - Text model: `https://github.com/VaasuDhawale/LifeLens/releases/download/v1.0.0-beta/LifeLens-AI-1.0.0-text-model-e5-small-int8.zip`
   - Visual model: `https://github.com/VaasuDhawale/LifeLens/releases/download/v1.0.0-beta/LifeLens-AI-1.0.0-visual-model-clip-vit-b32-fp16.zip`
