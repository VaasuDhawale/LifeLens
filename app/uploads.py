import re
import zipfile
from pathlib import Path

from anyio import open_file
from fastapi import HTTPException, UploadFile
from PIL import Image

IMAGE_FORMATS = {
    ".bmp": ("BMP", "image/bmp"),
    ".gif": ("GIF", "image/gif"),
    ".jpeg": ("JPEG", "image/jpeg"),
    ".jpg": ("JPEG", "image/jpeg"),
    ".png": ("PNG", "image/png"),
    ".tif": ("TIFF", "image/tiff"),
    ".tiff": ("TIFF", "image/tiff"),
    ".webp": ("WEBP", "image/webp"),
}
PDF_MIME = "application/pdf"
DOCX_MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
_TEXT_SUFFIXES = {
    ".csv", ".htm", ".html", ".json", ".log", ".md", ".py", ".rtf",
    ".text", ".tsv", ".txt", ".xml", ".yaml", ".yml",
}
_MEDIA_TYPES = {
    **{suffix: "text/plain" for suffix in _TEXT_SUFFIXES},
    **{suffix: details[1] for suffix, details in IMAGE_FORMATS.items()},
    ".pdf": PDF_MIME,
    ".docx": DOCX_MIME,
}
_MAX_IMAGE_PIXELS = 32_000_000
_MAX_DOCX_UNCOMPRESSED = 100 * 1024 * 1024
_INVALID_FILENAME = re.compile(r'[<>:"/\\|?*\x00-\x1f]')
_RESERVED_NAMES = {"CON", "PRN", "AUX", "NUL", *(f"COM{i}" for i in range(1, 10)), *(f"LPT{i}" for i in range(1, 10))}


def upload_name(filename: str | None) -> str:
    name = filename or ""
    if (
        not name
        or len(name) > 180
        or _INVALID_FILENAME.search(name)
        or name.endswith((".", " "))
        or name.split(".", 1)[0].upper() in _RESERVED_NAMES
    ):
        raise HTTPException(422, "Use a valid filename for the upload.")
    return name


def safe_media_type(path: Path) -> str | None:
    return _MEDIA_TYPES.get(path.suffix.lower())


async def save_upload(upload: UploadFile, target: Path, limit: int) -> None:
    if upload.size is not None and upload.size > limit:
        raise HTTPException(413, "The uploaded file exceeds its size limit.")
    count = 0
    async with await open_file(target, "xb") as destination:
        while chunk := await upload.read(1024 * 1024):
            count += len(chunk)
            if count > limit:
                raise HTTPException(413, "The uploaded file exceeds its size limit.")
            await destination.write(chunk)
    if not count:
        raise HTTPException(422, "Choose a non-empty file.")


def validate_upload_content(path: Path) -> None:
    media_type = safe_media_type(path)
    try:
        if media_type is None:
            raise HTTPException(415, "This file type is unsupported.")
        suffix = path.suffix.lower()
        if suffix in IMAGE_FORMATS:
            with Image.open(path) as image:
                if image.format != IMAGE_FORMATS[suffix][0]:
                    raise ValueError("Mismatched image format.")
                if image.width * image.height > _MAX_IMAGE_PIXELS:
                    raise HTTPException(413, "The image exceeds its pixel limit.")
                image.verify()
        elif media_type == DOCX_MIME:
            _validate_docx(path)
        else:
            with path.open("rb") as source:
                sample = source.read(64 * 1024)
            if media_type == PDF_MIME:
                if not sample.startswith(b"%PDF-"):
                    raise ValueError("Invalid PDF header.")
            else:
                _validate_text(sample)
    except Image.DecompressionBombError as exc:
        raise HTTPException(413, "The image exceeds its pixel limit.") from exc
    except (OSError, ValueError, zipfile.BadZipFile, KeyError, SyntaxError) as exc:
        raise HTTPException(422, "The file contents do not match a supported format.") from exc


def _validate_docx(path: Path) -> None:
    with zipfile.ZipFile(path) as archive:
        members = archive.infolist()
        uncompressed = sum(member.file_size for member in members)
        if len(members) > 4096 or uncompressed > _MAX_DOCX_UNCOMPRESSED:
            raise HTTPException(413, "The document exceeds its expansion limit.")
        if any(member.flag_bits & 1 for member in members):
            raise ValueError("Encrypted documents cannot be read.")
        archive.getinfo("[Content_Types].xml")
        archive.getinfo("word/document.xml")


def _validate_text(sample: bytes) -> None:
    encoding = "utf-16" if sample.startswith((b"\xff\xfe", b"\xfe\xff")) else "utf-8-sig"
    try:
        text = sample.decode(encoding)
    except UnicodeDecodeError:
        text = sample.decode("latin-1")
    if "\x00" in text or sum(ord(char) < 32 and char not in "\r\n\t\f" for char in text) > len(text) / 20:
        raise ValueError("Invalid text content.")
