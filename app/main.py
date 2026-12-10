import logging
from contextlib import asynccontextmanager

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import JSONResponse

from app.config import get_settings
from app.dependencies import get_file_watcher_service
from app.http_policy import LocalHTTPPolicy
from routes import clusters, files, health, indexing, remote, search
from services.vector_db import VectorDBError

logger = logging.getLogger(__name__)


@asynccontextmanager
async def lifespan(application: FastAPI):
    settings = get_settings()
    watcher = None
    if settings.enable_file_watcher:
        try:
            watcher = get_file_watcher_service()
            await watcher.start()
            if watcher.last_error:
                logger.warning("One or more configured file watchers could not start.")
        except (OSError, VectorDBError):
            logger.warning("The file watcher could not load its storage.")

    try:
        yield
    finally:
        if watcher is not None:
            await watcher.stop()


def create_app() -> FastAPI:
    settings = get_settings()

    application = FastAPI(
        title=settings.app_name,
        version=settings.app_version,
        debug=False,
        description="Local-first backend for natural language search across personal files.",
        lifespan=lifespan,
    )

    @application.exception_handler(RequestValidationError)
    async def invalid_request(_: Request, exc: RequestValidationError) -> JSONResponse:
        errors = [
            {"loc": error["loc"], "msg": "Invalid value.", "type": error["type"]}
            for error in exc.errors()
        ]
        return JSONResponse({"detail": errors}, status_code=422)

    @application.exception_handler(VectorDBError)
    async def unavailable_index(_: Request, __: VectorDBError) -> JSONResponse:
        logger.warning("A request could not access the local vector index.")
        return JSONResponse({"detail": "The local vector index is unavailable."}, status_code=503)

    origins = list(dict.fromkeys([
        *settings.allowed_origins,
        "http://localhost:4173",
        "http://127.0.0.1:4173",
        "http://localhost:8000",
        "http://127.0.0.1:8000",
    ]))
    application.add_middleware(
        CORSMiddleware,
        allow_origins=origins,
        allow_credentials=False,
        allow_methods=["GET", "HEAD", "POST", "DELETE"],
        allow_headers=["Content-Type"],
    )
    application.add_middleware(
        LocalHTTPPolicy,
        allowed_origins=origins,
        api_prefix=settings.api_prefix,
        max_upload_bytes=settings.max_upload_bytes,
        enable_remote_access=settings.enable_remote_access,
    )

    application.include_router(health.router, prefix=settings.api_prefix)
    application.include_router(search.router, prefix=settings.api_prefix)
    application.include_router(indexing.router, prefix=settings.api_prefix)
    application.include_router(files.router, prefix=settings.api_prefix)
    application.include_router(clusters.router, prefix=settings.api_prefix)
    application.include_router(remote.router, prefix=settings.api_prefix)

    return application


app = create_app()
