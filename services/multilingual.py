"""Unicode search normalization, tokenization, and script metadata."""

import unicodedata
from functools import lru_cache
from typing import Any

import regex
from py3langid.langid import MODEL_FILE, LanguageIdentifier


UNICODE_WORD_PATTERN = regex.compile(r"[\p{L}\p{M}\p{N}]+")
WORD_CHARACTER = r"[\p{L}\p{M}\p{N}]"
UNSPACED_SCRIPT = r"[\p{Han}\p{Hiragana}\p{Katakana}]"
UNSPACED_RUN = regex.compile(rf"{UNSPACED_SCRIPT}+")
TOKEN_PATTERN = regex.compile(
    rf"{UNSPACED_SCRIPT}+|(?:(?!{UNSPACED_SCRIPT}){WORD_CHARACTER})"
    rf"(?:(?!{UNSPACED_SCRIPT}){WORD_CHARACTER}|[\u200c\u200d](?={WORD_CHARACTER}))*"
)
LETTER_SCRIPT = regex.compile(
    "|".join(
        rf"(?P<{name}>\p{{Script={name}}})"
        for name in (
            "Latin", "Devanagari", "Bengali", "Gurmukhi", "Gujarati", "Oriya",
            "Tamil", "Telugu", "Kannada", "Malayalam", "Arabic", "Hebrew",
            "Thai", "Cyrillic", "Han", "Hiragana", "Katakana", "Hangul",
        )
    )
)


def normalize_unicode(text: str, form: str = "NFC") -> str:
    """Normalize canonically while preserving accents and vowel signs."""
    return unicodedata.normalize(form, text) if text else ""


def tokenize_unicode_keywords(text: str) -> list[str]:
    """Split words and use overlapping bigrams for unspaced Han and kana text."""
    tokens = []
    for match in TOKEN_PATTERN.finditer(normalize_unicode(text).casefold()):
        token = match.group()
        if len(token) > 1 and UNSPACED_RUN.fullmatch(token):
            tokens.extend(token[index:index + 2] for index in range(len(token) - 1))
        else:
            tokens.append(token)
    return tokens


def strip_accents(text: str) -> str:
    """Return an accent-free representation for callers that explicitly request it."""
    decomposed = unicodedata.normalize("NFD", text)
    return normalize_unicode("".join(char for char in decomposed if unicodedata.category(char) != "Mn"))


def _script_counts(text: str) -> dict[str, int]:
    counts: dict[str, int] = {}
    for match in LETTER_SCRIPT.finditer(text):
        script = match.lastgroup
        if script is not None and match.group().isalpha():
            counts[script] = counts.get(script, 0) + 1
    return counts


def detect_script(text: str) -> str:
    """Identify the predominant script, defaulting to Latin for neutral text."""
    counts = _script_counts(text)
    return max(counts, key=counts.get, default="Latin")


@lru_cache(maxsize=1)
def _language_identifier() -> LanguageIdentifier:
    return LanguageIdentifier.from_model_file(MODEL_FILE, norm_probs=True, min_confidence=0.25)


def _identify_languages(text: str) -> tuple[str, list[str]]:
    sample = normalize_unicode(text[:8_000])
    if sum(char.isalpha() for char in sample) < 20:
        return "und", []

    identifier = _language_identifier()
    primary, _ = identifier.classify(sample)
    detected = set()
    if primary not in {"und", "zxx"}:
        detected.add(primary)
    else:
        primary = "und"

    sections = regex.split(r"\n+|(?<=[.!?。！？।])\s+", sample)
    for section in [section for section in sections if len(section) >= 30][:8]:
        language, confidence = identifier.classify(section)
        if confidence >= 0.45 and language not in {"und", "zxx"}:
            detected.add(language)
    return primary, sorted(detected)


def get_language_metadata(text: str) -> dict[str, Any]:
    """Report local language estimates and Unicode script evidence."""
    counts = _script_counts(text)
    scripts = sorted(counts, key=counts.get, reverse=True)
    families = {"Japanese" if script in {"Han", "Hiragana", "Katakana"} else script for script in scripts}
    primary_language, languages = _identify_languages(text)
    return {
        "primary_script": scripts[0] if scripts else "Latin",
        "scripts": scripts,
        "language": primary_language,
        "languages": languages,
        "is_multilingual": len(families) > 1 or len(languages) > 1,
    }
