# Model management
The bundled catalog lists exact versions, HTTPS locations, byte counts and SHA-256 values. MiniLM, OpenCLIP and multilingual E5 use local safetensors only. The app never extracts downloaded archives. Import expects a directory containing the original named files. Invalid or interrupted transfers do not replace the active pointer. Pause is in-process. Retry after a failed request starts again. Updates require a newer bundled manifest. CPU is the packaged execution target.

OCR uses a private Tesseract build with individually verified tessdata_fast language files. Redistribution and third-party notices need review before release. A successful integrity check does not establish retrieval or OCR accuracy.

## Fixes & verified results (2026-12-23)
- Fixed `desktop/manager.py`: added `Verifying` to the busy-state guard and cleaned up superseded 32-hex version directories after atomic `active` pointer replacement so `Repair`/`Update` do not leak disk space.
- Corrupt offline import rejected (`Verification or transfer failed`), active pointer untouched: PASS.
- Live HTTPS install (`eng`, 4.1 MB from pinned `tessdata_fast` commit): PASS (`2105 ms`).
- Offline import (`hin`, `mar`): PASS.
- Startup recovery (`recover()`) detects tampered active model → `Repair needed`; subsequent repair restores model and deletes old version directory: PASS.
- Pause → Resume → Cancel on `visual` (605 MB offline transfer): PASS (`Cancelled`).
- Uninstall (`visual`, `eng`): PASS — managed version folders and `tessdata/*.traineddata` removed.
- `multilingual-e5-small` pinned catalog HEAD check: PASS (`9/9` files HTTP 200 with matching `Content-Length`; full 470 MB live download & retrieval run NOT TESTED in this session).
- OCR verification with `eng+hin+mar` and Windows `Nirmala.ttc` / `arial.ttf`:
  - English (`eng`): **Verified** — `'ORCHID LANTERN 7429'` exact match.
  - Marathi (`mar`): **Verified** — `'मराठी सहल मुंबई'` exact match.
  - Hindi (`hin`): **Verified (partial on unshaped synthetic image)** — `'नमस्ते भारत विज्ञान'` returned `'नमस्\u200cते भारत वजिजान'` (Pillow without `libraqm`/HarfBuzz does not shape Devanagari matras/conjuncts when generating the synthetic PNG; real shaped PDFs/images should be tested separately).
