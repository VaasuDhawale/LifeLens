# LifeLens AI

LifeLens AI is a local-first, AI-powered personal search engine for finding documents, notes, PDFs, images, screenshots, and files with natural language. It combines keyword-first ranking, OCR, text extraction, CLIP image embeddings, Sentence-BERT text embeddings, and FAISS vector search in a React dashboard.

> **📱 [Download LifeLens for Android (`LifeLens-AI.apk`)](https://github.com/VaasuDhawale/LifeLens/raw/main/LifeLens-AI.apk)** (`136.4 MB`, Android 7.0+ Beta, debug-signed) — or view all assets on **[GitHub Releases](https://github.com/VaasuDhawale/LifeLens/releases)**.  
> *Note:* For full offline Semantic and Visual AI search, also import the separate [Text & Visual AI model packages](https://github.com/VaasuDhawale/LifeLens/releases) in **Settings → On-Device AI Model** / **On-Device Visual AI Model**.

## Screenshots

The dashboard and searches below use a demo library with sample files.

### Dashboard

![LifeLens dashboard with the image library open](docs/assets/dashboard.jpg)

<details>
<summary>Document search results</summary>

![Exact search for Goa trip across demo documents](docs/assets/search-results.jpg)

</details>

<details>
<summary>Marathi keyword search in dark mode</summary>

![Marathi search results for गोवा in the LifeLens dashboard](docs/assets/multilingual-search.jpg)

</details>

## Overview

Modern personal files are scattered across folders, formats, screenshots, PDFs, notes, and project archives. LifeLens AI indexes that digital workspace locally and lets users search it with queries such as:

- `Find my DBMS notes`
- `Goa trip photos`
- `DAX formulas`
- `AI project files`

The project is privacy-focused by design. Files are indexed locally, embeddings are stored locally, and search runs against a local FastAPI backend.

## Features

- Natural language search across files, documents, notes, PDFs, images, and screenshots.
- CLIP-based image embeddings for visual search.
- Sentence-BERT text embeddings for semantic text search.
- FAISS-backed vector storage with persistent metadata.
- Exact, Keyword, Semantic, and Hybrid search modes.
- Keyword-first ranking to reduce irrelevant semantic matches.
- Similarity threshold filtering for stricter search control.
- OCR support for images and PDFs through Tesseract.
- Full text extraction from PDF, TXT, Markdown, and DOCX files.
- Real-time file monitoring with Watchdog.
- Smart grouping for related files and collections.
- React dashboard with library filters, sorting, and grid and list views.
- Right-side preview panel for images, documents, metadata, scores, and match explanations.

## Architecture

```text
LifeLens AI
|-- FastAPI backend
|   |-- Routes: search, indexing, files, health, clusters
|   |-- Services: embeddings, OCR, indexing, FAISS, ranking, clustering
|   `-- Models: typed request/response schemas
|-- Local vector database
|   |-- database/faiss/text/
|   `-- database/faiss/images/
|-- File indexing script
|   `-- index_files.py
`-- React frontend
    |-- Search experience
    |-- Result cards
    |-- Preview panel
    `-- Library and collections
```

See [PROJECT_ARCHITECTURE.md](PROJECT_ARCHITECTURE.md) for a deeper technical breakdown.

## Tech Stack

**Backend**

- Python
- FastAPI
- Pydantic Settings
- FAISS
- Sentence Transformers
- OpenCLIP
- PyTorch
- Pillow
- PyPDF
- PyMuPDF
- pytesseract
- Watchdog

**Frontend**

- React
- Vite
- TypeScript
- Tailwind CSS
- Framer Motion
- Lucide React

## Installation Guide

### 1. Clone the repository

```bash
git clone https://github.com/VaasuDhawale/LifeLens.git
cd LifeLens
```

### 2. Create a backend environment

```bash
python -m venv .venv
```

Activate it:

```bash
# Windows PowerShell
.\.venv\Scripts\Activate.ps1

# macOS / Linux
source .venv/bin/activate
```

Install Python dependencies:

```bash
pip install -r requirements.txt
```

### 3. Configure environment variables

Copy the example environment file:

```bash
cp .env.example .env
```

On Windows PowerShell:

```powershell
Copy-Item .env.example .env
```

Update values only when needed. If Tesseract is not available on `PATH`, set `TESSERACT_CMD` to the absolute path of the executable.

The default text and image models use local cached SafeTensors weights. On a fresh machine, set SBERT_ALLOW_DOWNLOAD and CLIP_ALLOW_DOWNLOAD to true for the first model downloads, then set them to false for offline use.

### 4. Install frontend dependencies

```bash
cd frontend
npm install
```

## Usage Instructions

### Start on Windows

Open two PowerShell terminals in the repository root. Start the backend in the first terminal.

```powershell
.\backend\start.ps1
```

Start the frontend in the second terminal.

```powershell
Set-Location -LiteralPath '.\frontend'
npm.cmd run dev
```

Open http://127.0.0.1:5173. Vite uses port 5173 and proxies API requests to port 8000. Release either port if another checkout is listening there. The launcher fails on a detected port conflict so each terminal points to the same repository.

Local file indexing is scoped to the configured roots. Set INDEX_ALLOWED_ROOTS in the project .env to allow another folder. The dashboard can upload supported files directly into its managed storage.


### Start the backend

From the repository root:

```bash
python -m uvicorn app.main:app --host 127.0.0.1 --port 8000 --no-access-log
```

The backend runs at:

```text
http://127.0.0.1:8000
```

Health check:

```text
GET http://127.0.0.1:8000/api/v1/health
```

### Index sample files

From the repository root:

```bash
python index_files.py
```

By default, this indexes `test_data/`. To index another folder:

```bash
python index_files.py "path/to/folder"
```

Generated FAISS indexes and metadata are written under `database/faiss/`. These files are ignored by Git because they are local runtime artifacts.

### Start the frontend

```bash
cd frontend
npm run dev
```

The frontend runs at:

```text
http://127.0.0.1:5173
```

### Search API

```text
POST http://127.0.0.1:8000/api/v1/search
```

Example payload:

```json
{
  "query": "final year project",
  "threshold": 0.45,
  "mode": "hybrid",
  "limit": 24
}
```

Search modes:

- `exact` matches Unicode-normalized literal phrases in filenames and content.
- `keyword` ranks matching terms and uses the threshold for lexical coverage.
- `semantic` searches normalized document and image vectors with separate scores.
- `hybrid` combines eligible lexical, text and visual rankings with reciprocal rank fusion.

See [Project Repair](docs/Project-Repair/FINAL-PROJECT-REPAIR-REPORT.md) for test results, storage compatibility and a separate multilingual model setup.

## Android Download (Beta Pre-Release)

Download and install LifeLens AI directly on your Android phone from **[GitHub Releases](https://github.com/VaasuDhawale/LifeLens/releases)** (`v1.0.0-beta` pre-release — no USB cable required):

- **Installable Beta APK:** `LifeLens-AI-1.0.0-beta.apk` (`136.4 MB` / `136,432,009` bytes, debug-signed for personal Beta testing)
- **Offline Text AI Model (MIT):** `LifeLens-AI-1.0.0-text-model-e5-small-int8.zip` (`83.9 MB` / `83,876,256` bytes — `intfloat/multilingual-e5-small`)
- **Offline Visual AI Model (MIT):** `LifeLens-AI-1.0.0-visual-model-clip-vit-b32-fp16.zip` (`280.3 MB` / `280,295,280` bytes — `laion/CLIP-ViT-B-32`)
- **Requirements:** Android 7.0+ (`minSdkVersion 24`, `targetSdkVersion 35`), ~500 MB combined download (~1 GB recommended free storage after extraction & local indexing).
- **Quick Setup:** Install `LifeLens-AI-1.0.0-beta.apk`, then import both `.zip` files directly under **Settings → On-Device AI Model** and **Settings → On-Device Visual AI Model** (no manual unzipping needed). See [Installation Guide](release/android/INSTALLATION-GUIDE.md) or [Android Installation Guide](docs/Mobile/Phase-11/05-Installation-And-Upgrade-Guide.md).
- **Beta Limitations:** Debug-signed (`v1.0.0-beta`), physical-device runtime verification pending (`NOT TESTED`), and non-Latin visual text queries are not supported by the English CLIP text encoder.

## Android Application & Cross-Device Search (Phases 01–11)

LifeLens AI includes a native Android application (`com.vaasudhawale.lifelens`, Capacitor + Kotlin + Room + ONNX Runtime) that runs offline phone-local AI search and optionally connects to your Windows backend over authenticated private HTTPS.

- **Three Search Scopes:** `Phone` (100% offline local index, zero network requests), `Laptop` (authenticated private HTTPS remote search), and `All Files` (concurrent federated RRF `k = 60` ranking + SHA-256 duplicate grouping).
- **On-Device Offline AI & OCR:**
  - Text embeddings: `intfloat/multilingual-e5-small` (ONNX Runtime CPU, QUInt8, 384-d, MIT) supporting English, Marathi, Hindi, and multilingual semantic retrieval.
  - Visual embeddings: `laion/CLIP-ViT-B-32-laion2B-s34B-b79K` (ONNX Runtime CPU, FP16, 512-d, MIT) for text-to-image and image-to-image search (English verified).
  - Document extraction & OCR: `pdfbox-android`, Google ML Kit Text Recognition (Latin & Devanagari), and Office (`DOCX`/`PPTX`/`XLSX`) parsers.
- **Secure Offline Caching & Sync:** Explicitly saved laptop files are verified with SHA-256, encrypted at rest in app-private storage using Android Keystore AES-256-GCM, and indexed locally. Manual sync is the default; optional background WorkManager sync respects Wi-Fi-only and charging-only constraints.
- **Privacy & Security:** Remote access is disabled by default (`ENABLE_REMOTE_ACCESS=false`), reverse-proxy headers cannot impersonate localhost, bearer tokens are stored in Android Keystore AES-256-GCM, and cleartext non-loopback HTTP is blocked. See [Privacy Policy & Data Flow](docs/PRIVACY.md) and [Final Project Completion Report](docs/FINAL-PROJECT-COMPLETION-REPORT.md).

## ⚖️ License, Copyright & Commercial Terms

**Copyright (c) 2026 Vaasu Dhawale. All Rights Reserved.**

> **⚠️ COMMERCIAL / PAID SOFTWARE:**
> LifeLens AI is **not free or open-source software**. All copyrights, architectural patents, and intellectual property rights are exclusively owned by **Vaasu Dhawale**.
> 
> Any party wishing to run, deploy, integrate, distribute, or commercially use this software must obtain an official commercial license and pay the required licensing fees. Unauthorized use, copying, or hosting is strictly prohibited.
> 
> For licensing inquiries, pricing, or custom deployment permissions, please contact the author via [GitHub Profile](https://github.com/VaasuDhawale). See [LICENSE](LICENSE) for full legal terms.
