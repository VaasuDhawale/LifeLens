import logging
import stat
from datetime import datetime, timezone
from pathlib import Path
from tempfile import mkdtemp
from typing import Annotated, Any

from fastapi import APIRouter, Depends, File, HTTPException, Query, UploadFile
from fastapi.responses import FileResponse
from starlette.concurrency import run_in_threadpool

from app.config import Settings, get_settings
from app.dependencies import get_indexing_service
from app.local_files import check_no_links, request_path, upload_directory
from app.uploads import DOCX_MIME, safe_media_type, save_upload, upload_name, validate_upload_content
from models.file import FileListResponse, FileRemovalResponse, FileUploadResponse, LibraryFile
from services.indexing import FileIndexingService

router = APIRouter(prefix="/files", tags=["files"])
logger = logging.getLogger(__name__)
FilePathQuery = Annotated[str, Query(min_length=1, max_length=4096)]
Indexer = Annotated[FileIndexingService, Depends(get_indexing_service)]
FileSettings = Annotated[Settings, Depends(get_settings)]

PUBLIC_FILE_METADATA = {
    "content_source", "file_type", "is_multilingual", "language", "languages",
    "language_codes", "primary_script", "scripts", "suffix", "vector_count",
}


def public_file_metadata(metadata: dict[str, Any]) -> dict[str, Any]:
    return {key: value for key, value in metadata.items() if key in PUBLIC_FILE_METADATA}


def _indexed_records(
    indexer: FileIndexingService, *, include_coverage: bool = False,
) -> dict[Path, dict[str, Any]]:
    records: dict[Path, dict[str, Any]] = {}
    for database, channel in (
        (indexer.image_vector_db, "visual_indexed"),
        (indexer.text_vector_db, "text_indexed"),
    ):
        for record in database.list_metadata():
            try:
                path = request_path(record["file_path"])
            except HTTPException:
                continue
            if not include_coverage:
                records.setdefault(path, record)
                continue
            # An image can have both a visual vector and OCR text chunks.
            # Aggregate only booleans, leaving stored metadata and the primary record intact.
            if path not in records:
                records[path] = {
                    **record,
                    "coverage": {"visual_indexed": False, "text_indexed": False, "ocr_indexed": False},
                }
            flags = records[path]["coverage"]
            flags[channel] = True
            if channel == "text_indexed" and record["metadata"].get("content_source") == "ocr":
                flags["ocr_indexed"] = True
    return records


def _get_record(path: Path, indexer: FileIndexingService) -> dict[str, Any]:
    record = _indexed_records(indexer).get(path)
    if record is None:
        raise HTTPException(404, "File not found in the local library.")
    return record


def _library_file(path: Path, record: dict[str, Any], *, inspect: bool = False) -> LibraryFile:
    size = None
    modified_at = None
    try:
        check_no_links(path)
        info = path.lstat()
        if stat.S_ISREG(info.st_mode):
            size = info.st_size
            modified_at = datetime.fromtimestamp(info.st_mtime, tz=timezone.utc)
    except FileNotFoundError:
        pass
    except HTTPException:
        if inspect:
            raise
    except OSError as exc:
        if inspect:
            raise HTTPException(403, "The file is not accessible.") from exc
    return LibraryFile(
        path=path,
        file_name=record["file_name"],
        file_type=record["file_type"],
        size_bytes=size,
        modified_at=modified_at,
        metadata={**public_file_metadata(record["metadata"]), **record.get("coverage", {})},
    )


@router.get("", response_model=FileListResponse)
def list_files(
    indexer: Indexer,
    limit: Annotated[int, Query(ge=1, le=500)] = 100,
    offset: Annotated[int, Query(ge=0)] = 0,
) -> FileListResponse:
    records = _indexed_records(indexer, include_coverage=True)
    ordered = sorted(records, key=lambda path: (records[path]["file_name"].casefold(), str(path)))
    return FileListResponse(
        files=[_library_file(path, records[path]) for path in ordered[offset:offset + limit]],
        count=len(ordered),
    )


@router.get("/metadata", response_model=LibraryFile)
def file_metadata(path: FilePathQuery, indexer: Indexer) -> LibraryFile:
    local_path = request_path(path)
    return _library_file(local_path, _get_record(local_path, indexer), inspect=True)


@router.head("/preview", include_in_schema=False)
@router.get("/preview")
def preview_file(path: FilePathQuery, indexer: Indexer, download: bool = False) -> FileResponse:
    local_path = request_path(path)
    _get_record(local_path, indexer)
    check_no_links(local_path)
    if not local_path.is_file():
        raise HTTPException(404, "The source file is unavailable.")
    media_type = safe_media_type(local_path)
    if not download and (media_type is None or media_type == DOCX_MIME):
        raise HTTPException(415, "This file type has no browser preview.")

    if not download and media_type == "text/plain":
        with local_path.open("rb") as source:
            bom = source.read(2)
        if bom in {b"\xff\xfe", b"\xfe\xff"}:
            media_type = "text/plain; charset=utf-16"

    return FileResponse(
        path=local_path,
        media_type=media_type or "application/octet-stream",
        filename=local_path.name,
        content_disposition_type="attachment" if download else "inline",
    )


@router.post("/upload", response_model=FileUploadResponse, status_code=201)
async def upload_file(
    indexer: Indexer, settings: FileSettings, upload: UploadFile = File(...)
) -> FileUploadResponse:
    folder = None
    target = None
    accepted = False
    try:
        filename = upload_name(upload.filename)
        if safe_media_type(Path(filename)) is None:
            raise HTTPException(415, "This file type is unsupported.")
        root = upload_directory(settings)
        check_no_links(root)
        root.mkdir(parents=True, exist_ok=True)
        folder = Path(mkdtemp(prefix="file-", dir=root))
        target = folder / filename
        await save_upload(upload, target, min(settings.max_upload_bytes, settings.max_index_file_bytes))
        await run_in_threadpool(validate_upload_content, target)
        summary = await run_in_threadpool(indexer.index_path, target, recursive=False)
        if not summary.indexed_files:
            raise HTTPException(422, "The uploaded file could not be indexed.")
        accepted = True
        item = _library_file(target, _get_record(target, indexer), inspect=True)
        return FileUploadResponse(file=item)
    except OSError as exc:
        raise HTTPException(503, "The local upload storage is unavailable.") from exc
    finally:
        await upload.close()
        if folder is not None and not accepted:
            try:
                if target is not None:
                    target.unlink(missing_ok=True)
                folder.rmdir()
            except OSError:
                logger.warning("An incomplete upload could not be cleaned up.")


@router.delete("", response_model=FileRemovalResponse)
def remove_file(path: FilePathQuery, indexer: Indexer) -> FileRemovalResponse:
    local_path = request_path(path)
    if not indexer.remove_path(local_path):
        raise HTTPException(404, "File not found in the local library.")
    return FileRemovalResponse(path=local_path)
