# LifeLens AI

Find a PDF by a phrase you remember, a screenshot by the text inside it, or a photo by describing the scene. LifeLens builds a local index so you can search across folders even when you forget the filename.

[Desktop setup](#desktop-setup) · [Search API](#search-api) · [Android beta](#android-beta) · [Test results](#test-results) · [MIT license](LICENSE)

![LifeLens dashboard](docs/assets/dashboard-current.png)

<details>
<summary>Document search results</summary>

![Exact search for Goa trip across demo documents](docs/assets/search-results.jpg)

</details>

<details>
<summary>Marathi keyword search in dark mode</summary>

![Marathi search results for गोवा in the LifeLens dashboard](docs/assets/multilingual-search.jpg)

</details>

## Which search should I use?

| What you remember | Try | How it works |
| --- | --- | --- |
| A specific phrase | Exact · `Goa trip` | Looks for the normalized phrase in filenames and extracted text. |
| A few important words | Keyword · `DAX formulas` | Ranks matches by term coverage. Raise the threshold to narrow the results. |
| The idea behind a note | Semantic · `how databases prevent conflicting updates` | Compares vector representations of the query and indexed content. |
| A mix of names and concepts | Hybrid · `DBMS transaction notes` | Combines the rankings from keyword, text and image search. |
| A scene or a similar picture | Visual · `boats at sunset` | Uses OpenCLIP to compare a description or reference image with indexed photos. |

Visual search has dedicated endpoints. The main search API accepts the other four modes.

## How desktop search works

```mermaid
flowchart TD
    A["Selected files"] --> B["Extract text and run OCR"]
    A --> C["Encode images with OpenCLIP"]
    B --> D["Searchable text and filenames"]
    B --> E["Encode text with MiniLM"]
    E --> F["Local FAISS indexes"]
    C --> F
    G["React dashboard"] --> H["FastAPI search request"]
    H --> I["Retrieve and rank matches"]
    D --> I
    F --> I
    I --> J["Results and previews"]
```

The desktop defaults are `all-MiniLM-L6-v2` for text and `ViT-B-32` for images. Tesseract reads text in screenshots and scanned pages. For hybrid queries, [the ranking code](services/search_service.py) uses weighted reciprocal rank fusion. It combines positions in each result list, giving keyword matches a small boost. This avoids comparing a text similarity score directly with an image score.

The dashboard uses React, TypeScript, Vite and Tailwind CSS. The Python backend uses FastAPI, PyTorch and FAISS. Watchdog can monitor configured folders for changes. See the [architecture notes](PROJECT_ARCHITECTURE.md) and [privacy guide](docs/PRIVACY.md).

## Desktop setup

### One-command Windows installer (recommended)

> **Note:** The one-command installer below works **only after** a release (`LifeLens-Setup.exe`, `SHA256SUMS.txt`, and `install.ps1`) has been published to [`VaasuDhawale/LifeLens-Releases`](https://github.com/VaasuDhawale/LifeLens-Releases/releases).

Open **Windows PowerShell** (no Administrator rights, Python, or Node.js required) and run:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -Command "iwr -UseBasicParsing 'https://github.com/VaasuDhawale/LifeLens-Releases/releases/latest/download/install.ps1' | iex"
```

This downloads `LifeLens-Setup.exe` and `SHA256SUMS.txt`, verifies the SHA-256 checksum, installs LifeLens per-user into `%LOCALAPPDATA%\Programs\LifeLens`, launches the app, and removes temporary files. See [INSTALLATION-GUIDE.md](release/windows/install.ps1) and `docs/Desktop-Production/` for details.

<details>
<summary>Developer setup from source</summary>

The commands below use Windows PowerShell, Python 3.12 and Node.js 22.12+ with npm. Install Tesseract separately for OCR.

#### 1. Install dependencies

```powershell
git clone https://github.com/VaasuDhawale/LifeLens.git
Set-Location LifeLens
py -3.12 -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements.txt
if (-not (Test-Path .env)) { Copy-Item .env.example .env }
npm.cmd --prefix frontend ci
```

#### 2. Configure local search

Use [the example configuration](.env.example) as a reference. Keep your local `.env` private.

- **First model download** — If the weights are missing, set `SBERT_ALLOW_DOWNLOAD=true` and `CLIP_ALLOW_DOWNLOAD=true` before indexing. Once both models are cached, set both flags back to `false` and restart the backend for offline use.
- **OCR** — Set `TESSERACT_CMD` if Tesseract is outside your system path. The default language is English. Install matching language data before changing `OCR_LANGUAGE`.
- **Folders** — Add only the folders you want the manual indexing API to access to `INDEX_ALLOWED_ROOTS`. Configure `WATCH_DIRECTORIES` separately for automatic updates.

#### 3. Start the application

Open two PowerShell terminals in the cloned repository. In the first, start the API.

```powershell
.\backend\start.ps1
```

In the second, start the dashboard.

```powershell
npm.cmd --prefix frontend run dev
```

Open [LifeLens](http://127.0.0.1:5173). Vite proxies API requests to port 8000. If startup fails, check whether ports 5173 and 8000 are available.

#### 4. Try a search

Create a small text file containing `Goa trip itinerary`, upload it through the dashboard and wait for indexing to finish. Search for `Goa trip` in Exact mode. Open the result to check the matching text. Then try `Goa itinerary` in Keyword mode to see how word order affects retrieval.

For bulk indexing, run `.\.venv\Scripts\python.exe index_files.py "C:\Path\To\Folder"` from the repository root. The default index location is `database/faiss/`.

</details>

## Search API

Check [API health](http://127.0.0.1:8000/api/v1/health) first. A healthy server returns `"status": "ok"`. This check alone does not test model availability.

```powershell
$body = @{
    query = "Goa trip"
    mode = "hybrid"
    threshold = 0.45
    limit = 10
} | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri "http://127.0.0.1:8000/api/v1/search" -ContentType "application/json" -Body $body
```

| Endpoint | Input |
| --- | --- |
| `POST /api/v1/search` | JSON query of 1–500 characters, mode, threshold from 0 to 1, and limit from 1 to 100 |
| `GET /api/v1/search/visual` | Text description in the `q` parameter |
| `POST /api/v1/search/visual/image` | Reference image as a multipart upload |

See the [request schema](models/search.py) and [search routes](routes/search.py).

## Android beta

**Android 7.0+ · Debug-signed beta · Physical-device verification pending**

The Capacitor and Kotlin app offers three scopes. **Phone** searches the local index. **Laptop** requires a paired backend over private HTTPS. **All Files** combines both result lists. Remote access is disabled by default.

1. Check [GitHub Releases](https://github.com/VaasuDhawale/LifeLens/releases) for the beta APK and matching model packages.
2. For semantic search, import the multilingual E5 Small ZIP under **Settings → On-Device AI Model**.
3. For visual search, import the CLIP ViT-B/32 ZIP under **Settings → On-Device Visual AI Model**. Leave both archives zipped.

The Android visual text encoder expects English descriptions. Multilingual text retrieval and OCR use separate models. File permissions, indexing and search responsiveness still need verification on physical phones.

## Test results

The [Phase 11 report](docs/FINAL-PROJECT-COMPLETION-REPORT.md) records **83 passing automated tests** across 45 backend, 34 Android and 4 frontend tests. These figures describe that run. They do not measure retrieval accuracy or latency.

To check the desktop code from the repository root after setup, run the following commands.

```powershell
.\.venv\Scripts\python.exe -m pytest
node --test frontend/tests/dashboard.test.mjs
npm.cmd --prefix frontend run typecheck
npm.cmd --prefix frontend run build
```

For retrieval examples and model compatibility, see the [search evaluation report](docs/Project-Repair/FINAL-PROJECT-REPAIR-REPORT.md).

## Author

[Pranav Dhawale](https://github.com/VaasuDhawale)

## License

LifeLens is licensed under the [MIT License](LICENSE).
