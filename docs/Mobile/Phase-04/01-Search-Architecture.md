# 01 — Search Architecture

**Workspace:** `P:\New project 2` (`main` at `d22d397`)  
**Selected Lexical Index:** Room-persisted Inverted Lexical Index (`lexical_postings` + `lexical_doc_stats` in `LifeLensDatabase` `version = 3`, `MIGRATION_2_3`)

## Why Room Inverted Index Over SQLite FTS5
- Stock Android SQLite builds vary across OEMs (API 24–35): `FTS5` is not guaranteed on every Android device, and `FTS4` `unicode61` strips diacritics by default and lacks CJK bigram segmentation and punctuation-preserving technical token handling (`C++`, `COVID-19`).
- Storing `lexical_postings` (`term`, `file_id`, `filename_tf`, `content_tf`, `total_tf`) and `lexical_doc_stats` in Room guarantees identical Unicode/multilingual behavior on every Android API 24+ device, transactional consistency with `files`, and automatic cascade deletion.

## Modular Components (`com.vaasudhawale.lifelens.search`)
- `UnicodeNormalizer`, `MultilingualTokenizer`, `QueryProcessor`, `SnippetGenerator`, `SearchIndexRepository`, `ExactSearchEngine`, `KeywordSearchEngine`, `LocalSearchEngine`.
