from pathlib import Path
from tempfile import TemporaryDirectory

from fastapi import APIRouter, Depends, File, HTTPException, Query, UploadFile
from starlette.concurrency import run_in_threadpool

from app.config import Settings, get_settings
from app.dependencies import get_search_service
from app.uploads import IMAGE_FORMATS, save_upload, upload_name, validate_upload_content
from models.search import SearchMode, SearchQuery, SearchRequest, SearchResponse
from services.image_embedding import ImageEmbeddingError, InvalidImageError
from services.search_service import SearchService, VISUAL_TEXT_SIMILARITY_THRESHOLD
from services.text_embedding import TextEmbeddingError
from services.vector_db import VectorDBError

router = APIRouter(prefix="/search", tags=["search"])


@router.get("/visual", response_model=SearchResponse)
async def visual_text(
    q: SearchQuery,
    limit: int = Query(default=24, ge=1, le=100),
    threshold: float = Query(default=VISUAL_TEXT_SIMILARITY_THRESHOLD, ge=0, le=1),
    search_service: SearchService = Depends(get_search_service),
) -> SearchResponse:
    try:
        return await search_service.search_visual_text(q, limit, threshold)
    except ValueError as exc:
        raise HTTPException(status_code=422, detail="The search input could not be processed.") from exc
    except (ImageEmbeddingError, TextEmbeddingError, VectorDBError) as exc:
        raise HTTPException(status_code=503, detail="A required local search model or index is unavailable.") from exc


@router.post("/visual/image", response_model=SearchResponse)
async def visual_image(
    upload: UploadFile = File(...),
    limit: int = Query(default=24, ge=1, le=100),
    threshold: float = Query(default=0.6, ge=0, le=1),
    search_service: SearchService = Depends(get_search_service),
    settings: Settings = Depends(get_settings),
) -> SearchResponse:
    try:
        suffix = Path(upload_name(upload.filename)).suffix.lower()
        if suffix not in IMAGE_FORMATS:
            raise HTTPException(status_code=415, detail="Unsupported image format.")
        with TemporaryDirectory(prefix="lifelens-image-query-") as temp_dir:
            path = Path(temp_dir) / f"query{suffix}"
            await save_upload(upload, path, settings.max_upload_bytes)
            await run_in_threadpool(validate_upload_content, path)
            return await search_service.search_visual_image(path, limit, threshold)
    except InvalidImageError as exc:
        raise HTTPException(status_code=422, detail="The search input could not be processed.") from exc
    except (ImageEmbeddingError, TextEmbeddingError, VectorDBError) as exc:
        raise HTTPException(status_code=503, detail="A required local search model or index is unavailable.") from exc
    finally:
        await upload.close()


@router.post("", response_model=SearchResponse, response_model_exclude_none=True)
async def search_files(
    request: SearchRequest,
    search_service: SearchService = Depends(get_search_service),
) -> SearchResponse:
    try:
        return await search_service.search(request)
    except ValueError as exc:
        raise HTTPException(status_code=400, detail="The search input could not be processed.") from exc
    except (ImageEmbeddingError, TextEmbeddingError, VectorDBError) as exc:
        raise HTTPException(status_code=503, detail="A required local search model or index is unavailable.") from exc


@router.get("", response_model=SearchResponse, response_model_exclude_none=True)
async def search_files_get(
    q: SearchQuery,
    limit: int = Query(default=10, ge=1, le=100),
    threshold: float = Query(default=0.45, ge=0, le=1),
    mode: SearchMode = SearchMode.HYBRID,
    search_service: SearchService = Depends(get_search_service),
) -> SearchResponse:
    try:
        return await search_service.search(
            SearchRequest(query=q, limit=limit, threshold=threshold, mode=mode)
        )
    except ValueError as exc:
        raise HTTPException(status_code=400, detail="The search input could not be processed.") from exc
    except (ImageEmbeddingError, TextEmbeddingError, VectorDBError) as exc:
        raise HTTPException(status_code=503, detail="A required local search model or index is unavailable.") from exc
