# 04 — Duplicate Detection

- **Content-Addressed Deduplication:** Every hashed file resolves to `contentId = "cnt_<sha256[:24]>"` in the `contents` table (`UNIQUE(sha256)`).
- **Preserved File Identities:** Multiple `FileEntity` rows (e.g., identical photos or PDFs in different folders) reference the same `content_id` while retaining independent `file_id`, `source_id`, `uri_string`, and permission boundaries.
- **No Auto-Deletion:** Original duplicate files are never deleted. Unreferenced `contents` rows are cleaned up via `deleteOrphanedContents()` only when all referencing `files` are removed.
- **Duplicate Count Query:** `FileDao.countDuplicateHashGroups()` reports the exact count of shared content hashes.
