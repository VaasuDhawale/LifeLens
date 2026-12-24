# Per-user storage
Windows LocalApplicationData supplies the LifeLens root. SQLite holds permissions, saved items, progress checkpoints, extracted text, hashes and float32 embeddings in one file under Database. VectorIndexes is reserved for a future on-disk acceleration cache. The app builds FAISS views from matching rows. Models, Temporary, Logs, Configuration, Backups, Thumbnails and Cache remain separate from the installation. There is no persistent query history or imported pairing state.

No implicit migration from a checkout. Do not copy legacy indexes or credentials into a new account. Existing installations can select original folders again.
