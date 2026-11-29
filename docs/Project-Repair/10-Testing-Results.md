# Testing results

| Check | Result |
| --- | --- |
| Initial Python baseline | Collection failed before tests ran because the application's Unicode regex was invalid. Unbounded discovery also included scratch and checkpoint scripts. |
| Final Python suite | 36 passed in 13.12 seconds, with three FAISS SWIG deprecation warnings. Covers API contracts and security validation, search regressions, Unicode, persistence, changed and duplicate inputs, model mismatch, and concurrent writers. |
| Frontend | 4 tests passed. TypeScript and Vite production build passed. Tests use the actual React entry point and verify API request/response handling. |
| Browser development | Restored dashboard on port 5173 with a copied index. Verified upload, refreshed library, Exact result, preview, download, Escape, navigation and visual search. |
| Browser production preview | Restored dashboard on port 4173, connected to normal backend. Original index reported 19 library files and two Exact DAX results at threshold 1. Verified image filter, sorting, grid and threshold controls. No console warnings or errors were observed. |
| Actual models and service restart | Two isolated HTTP runs passed. The default profile exercised MiniLM, CLIP, file operations, mixed retrieval and index recovery. The E5 profile exercised eight cross-language queries against a separate index. |
| Advisory checks | npm reported zero findings after updates. The Python application graph resolved 72 packages and pip-audit reported no known findings in that graph. |
| Corpus preservation | All four original FAISS and metadata files still match the recovery checkpoint. |

## Labeled retrieval

A five-document core fixture contained a DAX document, an unrelated document with DAXON, Goa travel material, mixed-language text and a text PDF. Exact DAX returned only the DAX document, Marathi term search found the mixed-language document, and “Goa trip” ranked the travel document first. The mixed-retrieval check returned both the relevant vehicle note and an image after a red sports car query.

| Case | Relevant rank | Precision@3 | Recall@3 | nDCG@3 |
| --- | ---: | ---: | ---: | ---: |
| MiniLM “Goa trip” | 1 | 0.333 | 1.0 | 1.0 |
| E5 English “Goa trip” | 1 | 0.333 | 1.0 | 1.0 |
| E5 Spanish, French, German, Hindi, Marathi, Arabic, Chinese and Japanese to English | 1 in each | 0.333 | 1.0 | 1.0 |
| CLIP mountain landscape, cat drawing and red sports car | 1 in each | 0.333 | 1.0 | 1.0 |
| CLIP similar-image search | 1 | 0.333 | 1.0 | 1.0 |

The fixture has one relevant item per query and uses a fixed denominator of three for Precision@3. Metrics apply to this fixture. Visual filenames are random and the labeled images are illustrations. A real authored Unicode PDF preserved exact French, Russian and Marathi snippets during an additional test. A project DOCX sample yielded 1,869 extracted characters. Real filesystem watchdog creation, modification and deletion were checked with an isolated deterministic encoder.

The final default-profile run reached health in 2.00 seconds, uploaded five documents in 7.84 seconds including first text model load, and answered a warm semantic request in 15 ms. The E5 profile reached health in 1.48 seconds, uploaded the documents in 10.69 seconds and answered its warm semantic request in 16 ms. Both profiles recovered their indexes after process restart without changing persisted file timestamps.

## Repeat from the Windows project

```powershell
Set-Location -LiteralPath 'P:\New project 2'
.\.venv\Scripts\python.exe -B -m pytest -p no:cacheprovider -q
.\.venv\Scripts\python.exe -B .\tests\live_retrieval.py
.\.venv\Scripts\python.exe -B .\tests\live_retrieval.py --text-model intfloat/multilingual-e5-small --model-cache .\tmp\lifelens-multilingual-models
Set-Location -LiteralPath 'P:\New project 2\frontend'
node --test .\tests\dashboard.test.mjs
npm.cmd run typecheck
npm.cmd run build
```

The live runner launches separate loopback ports and resets only its temporary stores. Both tested model profiles use cached SafeTensors weights. The benchmark and browser do not establish scanned OCR quality, long-run performance or universal language coverage.
