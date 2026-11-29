from fastapi import APIRouter, Depends, HTTPException

from app.config import Settings, get_settings
from app.dependencies import get_indexing_service
from app.local_files import permitted_index_path
from models.indexing import (
    IndexedBatchCounts,
    IndexingStatusResponse,
    IndexPathRequest,
    IndexPathResponse,
)
from services.indexing import FileIndexingError, FileIndexingService

router = APIRouter(prefix="/index", tags=["indexing"])


@router.get("/status", response_model=IndexingStatusResponse)
def get_indexing_status(
    indexing_service: FileIndexingService = Depends(get_indexing_service),
) -> IndexingStatusResponse:
    status = indexing_service.get_status()
    if status.index_location.is_absolute():
        return status.model_copy(update={"index_location": status.index_location.name})
    return status


@router.post("/path", response_model=IndexPathResponse)
async def index_path(
    request: IndexPathRequest,
    indexing_service: FileIndexingService = Depends(get_indexing_service),
    settings: Settings = Depends(get_settings),
) -> IndexPathResponse:
    target = permitted_index_path(request.path, settings, indexing_service.config.scan_directories)
    if not target.exists():
        raise HTTPException(404, "The requested file or directory was not found.")
    try:
        summary = await indexing_service.index_path_async(target, recursive=request.recursive)
    except FileNotFoundError as exc:
        raise HTTPException(404, "The requested file or directory was not found.") from exc
    except (OSError, FileIndexingError) as exc:
        raise HTTPException(403, "The requested path is not accessible.") from exc
    return IndexPathResponse(
        summary=IndexedBatchCounts(
            scanned_files=summary.scanned_files,
            indexed_files=summary.indexed_files,
            skipped_files=summary.skipped_files,
            failed_files=summary.failed_files,
        )
    )
