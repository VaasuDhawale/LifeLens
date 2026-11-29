# Remaining issues

| Status | Scope | Evidence and impact |
| --- | --- | --- |
| **Blocked** | Scanned PDF OCR | No Tesseract executable was detected in PATH or the inspected Windows install paths. The available scanned samples have no embedded text. OCR of Marathi and the other requested languages requires the corresponding engine and language data. |
| **Partially fixed** | Multilingual text and image retrieval | Canonical Unicode indexing, lexical matching, local language identification and a separate E5 setup are available. The legacy MiniLM index is the default. BGE-M3 and E5 base weights on this machine are incomplete. Full per-language semantic and OCR quality and multilingual CLIP relevance are unmeasured. |
| **Partially fixed** | Restart and data consistency | The index snapshot is atomic per FAISS store. An image and its OCR text can touch two stores, and an abrupt interruption between those writes still needs recovery by retry. |
| **Fixed but not verified** | Nondefault deployment and load | Current tests cover the Windows, CPU, trusted localhost configuration. GPU, large-library memory, sustained concurrent load, and other operating systems remain unmeasured. |
| **Not fixed** | Network sharing and multi-user operation | The API binds to the loopback interface and enforces local peer and host checks. There is no user isolation, authentication system, network deployment or remote threat-model verification. |
| **Not fixed** | Inherited virtualenv software | The existing virtualenv exposes system site packages. The application dependency graph resolves; unrelated inherited rembg and Streamlit packages require an older Pillow, so the unscoped pip check still reports those two conflicts. The user-wide Python installation was left untouched. |

The previous UI session could not be recreated exactly. The two different Git checkouts, the preserved working-tree dashboard, and the verified P: launches account for the reproducible workspace and startup issues.
