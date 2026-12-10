# 03 — Unicode Normalization & Multilingual Tokenization

- **Normalization (`UnicodeNormalizer`):** NFC normalization (`Normalizer.Form.NFC`) + `Locale.ROOT` case-folding, preserving accents (`résumé` == `re\u0301sume\u0301`), combining marks, and Devanagari vowel signs/conjuncts (`महाराष्ट्र`, `कृत्रिम बुद्धिमत्ता`, `गोवा सहल`).
- **Tokenization (`MultilingualTokenizer`):**
  - Preserves technical identifiers (`C++`, `COVID-19`, `node.js`).
  - Segments unspaced Han/Hiragana/Katakana runs into overlapping character bigrams (`東京旅行` -> `東京`, `京旅`, `旅行`).
- **Verified in Unit Tests:** English, Marathi/Hindi (Devanagari), French (accented/NFD), Japanese/CJK (`東京旅行`), and technical identifiers (`C++`, `COVID-19`). Other Indian/European/Arabic/Korean scripts are supported by Unicode `\p{L}\p{M}\p{N}` rules but not yet individually benchmarked on labeled corpora.
