# FAISS and data repairs

**Fixed and tested.** The current repository persists FAISS and JSON metadata, with no active SQLite layer. New writes commit a versioned single snapshot containing the index, metadata, stable vector IDs and model identity. A same-directory temporary file is flushed and replaced atomically. Cross-process locks serialize writers. The in-memory store checks persisted signatures before reloading.

SHA-256 fingerprints allow unchanged content to reuse stored vectors and extracted text. An edit replaces the file's previous vectors. Different paths with identical bytes keep separate library records while sharing embedding work. Deletion removes vector and metadata records and preserves original files. Watcher updates handle file changes, moves and removal. A real HTTP restart recovered test vectors without changing index snapshot timestamps.

The initial verified legacy corpus had 35 text vectors of dimension 384 and 7 image vectors of dimension 512, representing 19 distinct library files. The default compatibility pairing is MiniLM-L6-v2 for documents and OpenCLIP ViT-B-32 for images. An incompatible model or dimension produces an error and requires a separate index. The existing legacy pair and sources were preserved.

All four original files under P:\New project 2\database\faiss matched checkpoint SHA-256 hashes after verification. The runtime upload, removal and restart smoke used disposable copies or fresh isolated stores.
