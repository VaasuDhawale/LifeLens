# 09 — Accuracy Evaluation (`Phase04SearchEngineTest.kt`)

Evaluated on the synthetic multilingual labeled dataset (English, Marathi/Devanagari, French NFC/NFD, Japanese CJK, technical identifiers `C++` / `COVID-19`, plus a revoked-source negative example):

| Mode | Regression Cases Tested | Observed Accuracy |
| --- | --- | --- |
| **Exact Search** | `DAX` (0 false positives vs `taxonomy_notes.txt` and revoked `secret_dax.txt`), `machine learning`, `कृत्रिम बुद्धिमत्ता`, `C++`, `COVID-19`, NFD `re\u0301sume\u0301` | **100% Precision / 0 False Positives** on the regression set (including `threshold = 0.0`) |
| **Keyword Search (BM25)** | `DAX formulas`, `Goa trip`, `गोवा सहल`, `notes` (filename + content), strict threshold `0.85` | **Top-1 exact relevant hit** on all tested queries; revoked & unrelated files excluded |

> Note: These metrics reflect the synthetic labeled unit-test corpus; large-scale real-device user libraries remain untested without a physical Android device.
