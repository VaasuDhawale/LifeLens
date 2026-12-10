# 03 — Search Engine Accuracy & Multilingual Verification

## Retrieval Modes Verified
- **Exact Mode (`SearchMode.EXACT`):**
  - Uses `literal_pattern` with Unicode NFC normalization (`normalize_unicode`) and whole-word boundary assertions (`(?<!WORD_CHARACTER)...(?!WORD_CHARACTER)`) for spaced scripts.
  - Verified by `test_exact_search_no_semantic_leakage` and `test_exact_requires_an_in_order_literal_phrase_and_word_edges` — partial substrings (e.g., `DAX` inside unrelated tokens) and semantic-only neighbors do not leak into Exact results.
- **Keyword Mode (`SearchMode.KEYWORD`):**
  - Uses `tokenize_unicode_keywords` with overlapping bigrams for unspaced Han/Kana scripts and full Unicode word/mark preservation for Devanagari (Marathi/Hindi), Arabic, Cyrillic, and Latin scripts.
  - Verified by `test_keyword_threshold_and_multilingual_segmentation`.
- **Semantic & Hybrid Modes (`SearchMode.SEMANTIC`, `SearchMode.HYBRID`):**
  - Combines FAISS inner-product cosine similarity with Reciprocal Rank Fusion (`RRF_RANK_OFFSET = 20`, lexical weight `1.2`, vector weight `1.0`) and `VISUAL_RELEVANCE_SCALE = 1.8` (`0.45 / 0.25`).
  - Verified by `test_semantic_and_hybrid_admit_vector_only_matches_and_apply_threshold` and `test_cross_language_semantic_search`.
- **Visual Search (`GET /api/v1/search/visual`, `POST /api/v1/search/visual/image`):**
  - Text-to-image and image-to-image queries via OpenCLIP `ViT-B-32` (`laion2b_s34b_b79k`) with `unique_files=True` deduplication.
  - Verified by `test_main_search_finds_image_content_without_filename_match` and `test_visual_search_accepts_an_image_query`.

## Multilingual & OCR Status
- **Unicode Normalization & Script Detection:** NFC normalization preserves Devanagari matras/vowel signs and diacritics; `LETTER_SCRIPT` detects 18+ Unicode scripts; `py3langid` identifies document languages locally.
- **OCR Limitation (Verified on Host):** `tesseract.exe` is not installed on this Windows host, so scanned PDFs/images without embedded text raise `OCRExtractionError` safely and set `ocr_pending=True` on image records without crashing indexing. Live OCR for Marathi (`mar`), Hindi (`hin`), and English (`eng`) requires installing Tesseract OCR and corresponding `.traineddata` packs.
