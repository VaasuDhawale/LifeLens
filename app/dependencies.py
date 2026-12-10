from functools import lru_cache

from app.config import get_settings, project_path
from app.cross_device import (
    DeviceRegistry,
    PairingManager,
    RemoteAuditLogger,
    SharedSourceRegistry,
    SlidingWindowRateLimiter,
)
from services.clustering import SimilarityClusteringService
from services.file_watcher_service import FileWatcherConfig, FileWatcherService
from services.image_embedding import CLIPImageEmbeddingConfig, CLIPImageEmbeddingService
from services.indexing import FileIndexingConfig, FileIndexingService
from services.ocr import OCRConfig, OCRService
from services.search_service import SearchService
from services.text_embedding import (
    SentenceBERTTextEmbeddingConfig,
    SentenceBERTTextEmbeddingService,
)
from services.vector_db import FAISSVectorDB


@lru_cache
def get_search_service() -> SearchService:
    return SearchService(
        text_embedding_service=get_text_embedding_service(),
        image_embedding_service=get_image_embedding_service(),
        text_vector_db=get_text_vector_db_service(),
        image_vector_db=get_image_vector_db_service(),
    )


@lru_cache
def get_indexing_service() -> FileIndexingService:
    settings = get_settings()
    return FileIndexingService(
        config=FileIndexingConfig(
            index_dir=project_path(settings.index_dir),
            scan_directories=tuple(map(project_path, settings.watch_directories))
            if settings.watch_directories
            else FileIndexingConfig().scan_directories,
            enable_ocr=settings.enable_ocr,
            max_file_bytes=settings.max_index_file_bytes,
        ),
        image_embedding_service=get_image_embedding_service(),
        text_embedding_service=get_text_embedding_service(),
        ocr_service=get_ocr_service(),
        image_vector_db=get_image_vector_db_service(),
        text_vector_db=get_text_vector_db_service(),
    )


@lru_cache
def get_image_embedding_service() -> CLIPImageEmbeddingService:
    settings = get_settings()
    return CLIPImageEmbeddingService(
        CLIPImageEmbeddingConfig(
            model_name=settings.clip_model_name,
            pretrained=settings.clip_pretrained,
            device=settings.clip_device,
            allow_download=settings.clip_allow_download,
        )
    )


@lru_cache
def get_text_embedding_service() -> SentenceBERTTextEmbeddingService:
    settings = get_settings()
    return SentenceBERTTextEmbeddingService(
        SentenceBERTTextEmbeddingConfig(
            model_name=settings.sbert_model_name,
            device=settings.sbert_device,
            allow_download=settings.sbert_allow_download,
            normalize=settings.sbert_normalize,
            batch_size=settings.sbert_batch_size,
            max_chars=settings.sbert_max_chars,
        )
    )


@lru_cache
def get_ocr_service() -> OCRService:
    settings = get_settings()
    return OCRService(
        OCRConfig(
            language=settings.ocr_language,
            tesseract_cmd=settings.tesseract_cmd,
            pdf_dpi=settings.ocr_pdf_dpi,
            max_pdf_pages=settings.ocr_max_pdf_pages,
        )
    )


@lru_cache
def get_vector_db_service() -> FAISSVectorDB:
    settings = get_settings()
    return FAISSVectorDB(index_dir=project_path(settings.index_dir))


@lru_cache
def get_text_vector_db_service() -> FAISSVectorDB:
    settings = get_settings()
    return FAISSVectorDB(
        index_dir=project_path(settings.index_dir) / "text",
        model_id=get_text_embedding_service().model_id,
        legacy_model_id="sbert:sentence-transformers/all-MiniLM-L6-v2",
        legacy_dimension=384,
    )


@lru_cache
def get_image_vector_db_service() -> FAISSVectorDB:
    settings = get_settings()
    return FAISSVectorDB(
        index_dir=project_path(settings.index_dir) / "images",
        model_id=get_image_embedding_service().model_id,
        legacy_model_id="openclip:ViT-B-32:laion2b_s34b_b79k",
        legacy_dimension=512,
    )


@lru_cache
def get_clustering_service() -> SimilarityClusteringService:
    return SimilarityClusteringService(
        text_vector_db=get_text_vector_db_service(),
        image_vector_db=get_image_vector_db_service(),
    )


@lru_cache
def get_file_watcher_service() -> FileWatcherService:
    settings = get_settings()
    watch_directories = (
        tuple(map(project_path, settings.watch_directories))
        if settings.watch_directories
        else FileWatcherConfig().watch_directories
    )
    return FileWatcherService(
        indexing_service=get_indexing_service(),
        config=FileWatcherConfig(
            watch_directories=watch_directories,
            recursive=settings.file_watcher_recursive,
            settle_seconds=settings.file_watcher_settle_seconds,
        ),
        watch_directories=watch_directories,
    )


@lru_cache
def get_pairing_manager() -> PairingManager:
    settings = get_settings()
    return PairingManager(ttl_seconds=settings.remote_pairing_ttl_seconds)


@lru_cache
def get_device_registry() -> DeviceRegistry:
    settings = get_settings()
    return DeviceRegistry(store_path=project_path(settings.remote_token_store_path))


@lru_cache
def get_remote_rate_limiter() -> SlidingWindowRateLimiter:
    settings = get_settings()
    return SlidingWindowRateLimiter(max_requests=settings.remote_rate_limit_per_minute)


@lru_cache
def get_shared_source_registry() -> SharedSourceRegistry:
    settings = get_settings()
    return SharedSourceRegistry(store_path=project_path(settings.remote_shared_sources_path))


@lru_cache
def get_remote_audit_logger() -> RemoteAuditLogger:
    settings = get_settings()
    return RemoteAuditLogger(log_path=project_path(settings.remote_audit_log_path))
