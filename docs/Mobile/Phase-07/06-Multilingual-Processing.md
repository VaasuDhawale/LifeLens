# Phase 07 — Multilingual Processing

## Implementation
- File: [MultilingualLanguageDetector.kt](file:///P:/New%20project%202/frontend/android/app/src/main/java/com/vaasudhawale/lifelens/ocr/MultilingualLanguageDetector.kt)
- Normalizer & Tokenizer: [UnicodeNormalizer.kt](file:///P:/New%20project%202/frontend/android/app/src/main/java/com/vaasudhawale/lifelens/search/UnicodeNormalizer.kt), [MultilingualTokenizer.kt](file:///P:/New%20project%202/frontend/android/app/src/main/java/com/vaasudhawale/lifelens/search/MultilingualTokenizer.kt)

## Behavior
- Preserves NFC Unicode, Devanagari vowel signs (`\u093E`–`\u094D`), conjuncts, and `ळ` (`\u0933`).
- Distinguishes Marathi (`mr`) vs Hindi (`hi`) within Devanagari using `ळ` detection + function-word markers rather than script alone.
- Returns `"unknown"` for short/ambiguous strings (`< 6` chars).
