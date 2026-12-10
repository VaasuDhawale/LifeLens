"""Explicitly enabled, authenticated, read-only cross-device API routes."""

from __future__ import annotations

import hashlib
import io
from pathlib import Path
from tempfile import NamedTemporaryFile
from typing import Annotated

from fastapi import APIRouter, Depends, File, Header, HTTPException, Query, Request, UploadFile
from fastapi.responses import FileResponse, Response
from PIL import Image
from pydantic import BaseModel, Field

from app.config import Settings, get_settings, project_path
from app.cross_device import (
    ALL_REMOTE_SCOPES,
    DeviceRegistry,
    PairedDevice,
    PairingManager,
    RemoteAuditLogger,
    SharedSourceRegistry,
    SlidingWindowRateLimiter,
    is_private_or_loopback_ip,
    opaque_file_id,
)
from app.dependencies import (
    get_device_registry,
    get_indexing_service,
    get_pairing_manager,
    get_remote_audit_logger,
    get_remote_rate_limiter,
    get_search_service,
    get_shared_source_registry,
)
from app.http_policy import _has_proxy_headers
from app.local_files import check_no_links, request_path
from app.uploads import DOCX_MIME, IMAGE_FORMATS, safe_media_type
from models.search import SearchMode, SearchRequest
from services.indexing import FileIndexingService
from services.search_service import SearchService

router = APIRouter(prefix="/remote", tags=["remote"])


class PairingChallengeRequest(BaseModel):
    device_name: str = Field(min_length=1, max_length=80)


class PairingChallengeResponse(BaseModel):
    challenge_id: str
    code: str
    device_name: str
    scopes: list[str]
    expires_in_seconds: int


class PairingCompleteRequest(BaseModel):
    challenge_id: str = Field(min_length=8, max_length=128)
    code: str = Field(min_length=6, max_length=12)


class PairingCompleteResponse(BaseModel):
    device_id: str
    device_name: str
    token: str
    scopes: list[str]


class RemoteStatusResponse(BaseModel):
    enabled: bool
    read_only: bool
    shared_roots_count: int
    paired_devices_count: int


class RemoteSearchResultItem(BaseModel):
    file_id: str
    file_name: str
    file_type: str
    score: float
    snippet: str | None = None
    source_device: str = "laptop"
    source_id: str | None = None
    size_bytes: int | None = None
    modified_at: float | None = None
    content_sha256: str | None = None
    match_sources: list[str] = Field(default_factory=list)
    preview_path: str | None = None
    preview_available: bool = False
    download_available: bool = True


class RemoteSearchResponse(BaseModel):
    query: str
    mode: SearchMode
    results: list[RemoteSearchResultItem]
    count: int


def _compute_sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        while True:
            chunk = handle.read(65536)
            if not chunk:
                break
            digest.update(chunk)
    return digest.hexdigest()


def _require_loopback(request: Request) -> None:
    if _has_proxy_headers(request.headers):
        raise HTTPException(403, "Proxied requests cannot access desktop administration.")
    peer = request.client.host if request.client else ""
    if peer not in {"127.0.0.1", "::1", "localhost"}:
        raise HTTPException(403, "Device management is restricted to localhost.")


def _require_remote_enabled(settings: Settings = Depends(get_settings)) -> Settings:
    if not settings.enable_remote_access:
        raise HTTPException(403, "Cross-device remote access is disabled.")
    return settings


def _authenticate_remote_device(
    required_scope: str,
    request: Request,
    authorization: str | None,
    settings: Settings,
    registry: DeviceRegistry,
    limiter: SlidingWindowRateLimiter,
) -> PairedDevice:
    peer = request.client.host if request.client else ""
    if not is_private_or_loopback_ip(peer):
        raise HTTPException(403, "Remote access is restricted to private local networks.")
    if not authorization or not authorization.startswith("Bearer "):
        raise HTTPException(401, "Missing bearer device token.")
    token = authorization.removeprefix("Bearer ").strip()
    device = registry.authenticate(token, required_scope=required_scope)
    if device is None:
        raise HTTPException(401, "Invalid, expired, or revoked device token.")
    if not limiter.allow(device.device_id):
        raise HTTPException(429, "Remote API rate limit exceeded.")
    return device


def _shared_entries(settings: Settings, shared_registry: SharedSourceRegistry) -> list[tuple[str, str, Path]]:
    raw_entries = shared_registry.effective_roots(settings.remote_shared_roots)
    valid: list[tuple[str, str, Path]] = []
    for sid, label, root in raw_entries:
        try:
            resolved = request_path(project_path(root))
            check_no_links(resolved)
            valid.append((sid, label, resolved))
        except HTTPException:
            continue
    return valid


def _find_shared_entry(path: Path, shared_entries: list[tuple[str, str, Path]]) -> tuple[str, str] | None:
    for sid, label, root in shared_entries:
        if path.is_relative_to(root):
            return sid, label
    return None


def _resolve_shared_file(
    file_id: str,
    shared_entries: list[tuple[str, str, Path]],
    indexer: FileIndexingService,
) -> Path | None:
    if not shared_entries:
        return None
    for database in (indexer.image_vector_db, indexer.text_vector_db):
        for record in database.list_metadata():
            try:
                candidate = request_path(record["file_path"])
            except HTTPException:
                continue
            if _find_shared_entry(candidate, shared_entries) and opaque_file_id(candidate) == file_id:
                return candidate
    return None


@router.get("/status", response_model=RemoteStatusResponse)
def remote_status(
    request: Request,
    settings: Annotated[Settings, Depends(get_settings)],
    registry: Annotated[DeviceRegistry, Depends(get_device_registry)],
    shared_registry: Annotated[SharedSourceRegistry, Depends(get_shared_source_registry)],
) -> RemoteStatusResponse:
    _require_loopback(request)
    active_devices = [d for d in registry.list_devices() if not d["revoked"]]
    return RemoteStatusResponse(
        enabled=settings.enable_remote_access,
        read_only=True,
        shared_roots_count=len(_shared_entries(settings, shared_registry)),
        paired_devices_count=len(active_devices),
    )


class SharedSourceCreateRequest(BaseModel):
    root_path: str = Field(min_length=1, max_length=400)
    display_name: str | None = Field(default=None, max_length=80)


class PairingApproveRequest(BaseModel):
    scopes: list[str] | None = None


@router.post("/pair/request")
def request_pairing_approval(
    body: PairingCompleteRequest,
    request: Request,
    settings: Annotated[Settings, Depends(_require_remote_enabled)],
    pairing: Annotated[PairingManager, Depends(get_pairing_manager)],
    limiter: Annotated[SlidingWindowRateLimiter, Depends(get_remote_rate_limiter)],
    audit: Annotated[RemoteAuditLogger, Depends(get_remote_audit_logger)],
) -> dict:
    peer = request.client.host if request.client else ""
    if not is_private_or_loopback_ip(peer):
        raise HTTPException(403, "Pairing is restricted to private local networks.")
    if not limiter.allow(f"pair:{peer}"):
        raise HTTPException(429, "Too many pairing attempts.")
    pending = pairing.submit_for_approval(body.challenge_id, body.code)
    if pending is None:
        audit.record("pairing_failed", detail="invalid_or_expired_challenge")
        raise HTTPException(401, "Invalid or expired pairing challenge.")
    audit.record("pairing_pending", detail=pending.device_name)
    return {
        "challenge_id": pending.challenge_id,
        "status": pending.status,
        "device_name": pending.device_name,
    }


@router.get("/pair/pending")
def list_pending_pairings(
    request: Request,
    pairing: Annotated[PairingManager, Depends(get_pairing_manager)],
) -> dict:
    _require_loopback(request)
    return {"pending": pairing.list_pending()}


@router.post("/pair/{challenge_id}/approve")
def approve_pairing_request(
    challenge_id: str,
    request: Request,
    pairing: Annotated[PairingManager, Depends(get_pairing_manager)],
    registry: Annotated[DeviceRegistry, Depends(get_device_registry)],
    audit: Annotated[RemoteAuditLogger, Depends(get_remote_audit_logger)],
    body: PairingApproveRequest | None = None,
) -> dict:
    _require_loopback(request)
    scopes = body.scopes if body else None
    device = pairing.approve_pending(challenge_id, registry, scopes=scopes)
    if device is None:
        raise HTTPException(404, "Pending pairing request not found or expired.")
    audit.record("pairing_approved", device_id=device.device_id, detail=device.device_name)
    return {"challenge_id": challenge_id, "approved": True, "device_id": device.device_id}


@router.post("/pair/{challenge_id}/reject")
def reject_pairing_request(
    challenge_id: str,
    request: Request,
    pairing: Annotated[PairingManager, Depends(get_pairing_manager)],
    audit: Annotated[RemoteAuditLogger, Depends(get_remote_audit_logger)],
) -> dict:
    _require_loopback(request)
    if not pairing.reject_pending(challenge_id):
        raise HTTPException(404, "Pending pairing request not found.")
    audit.record("pairing_rejected", detail=challenge_id[:16])
    return {"challenge_id": challenge_id, "rejected": True}


@router.get("/pair/status/{challenge_id}")
def poll_pairing_status(
    challenge_id: str,
    request: Request,
    settings: Annotated[Settings, Depends(_require_remote_enabled)],
    pairing: Annotated[PairingManager, Depends(get_pairing_manager)],
    limiter: Annotated[SlidingWindowRateLimiter, Depends(get_remote_rate_limiter)],
) -> dict:
    peer = request.client.host if request.client else ""
    if not is_private_or_loopback_ip(peer):
        raise HTTPException(403, "Pairing is restricted to private local networks.")
    if not limiter.allow(f"pair_poll:{peer}"):
        raise HTTPException(429, "Too many pairing status checks.")
    status = pairing.pickup_status(challenge_id)
    if status is None:
        raise HTTPException(404, "Pairing request not found or expired.")
    return status


@router.get("/shared-sources")
def list_shared_sources(
    request: Request,
    settings: Annotated[Settings, Depends(get_settings)],
    shared_registry: Annotated[SharedSourceRegistry, Depends(get_shared_source_registry)],
) -> dict:
    _require_loopback(request)
    return {
        "sources": [
            {"source_id": sid, "display_name": label, "root_path": str(root)}
            for sid, label, root in _shared_entries(settings, shared_registry)
        ]
    }


@router.post("/shared-sources")
def add_shared_source(
    body: SharedSourceCreateRequest,
    request: Request,
    shared_registry: Annotated[SharedSourceRegistry, Depends(get_shared_source_registry)],
    audit: Annotated[RemoteAuditLogger, Depends(get_remote_audit_logger)],
) -> dict:
    _require_loopback(request)
    raw = body.root_path.strip()
    if raw.startswith("\\\\") or (len(raw) > 2 and ":" in raw[2:]):
        raise HTTPException(400, "UNC paths and alternate data streams are not allowed.")
    resolved = request_path(raw)
    check_no_links(resolved)
    if not resolved.is_dir():
        raise HTTPException(400, "Shared path must be an existing directory.")
    src = shared_registry.add_source(resolved, body.display_name)
    audit.record("shared_source_added", detail=src.source_id)
    return {"source": {"source_id": src.source_id, "display_name": src.display_name}}


@router.delete("/shared-sources/{source_id}")
def remove_shared_source(
    source_id: str,
    request: Request,
    shared_registry: Annotated[SharedSourceRegistry, Depends(get_shared_source_registry)],
    audit: Annotated[RemoteAuditLogger, Depends(get_remote_audit_logger)],
) -> dict:
    _require_loopback(request)
    if not shared_registry.remove_source(source_id):
        raise HTTPException(404, "Shared source not found.")
    audit.record("shared_source_removed", detail=source_id)
    return {"source_id": source_id, "removed": True}


@router.get("/audit")
def get_remote_audit(
    request: Request,
    audit: Annotated[RemoteAuditLogger, Depends(get_remote_audit_logger)],
) -> dict:
    _require_loopback(request)
    return {"events": audit.recent(40)}


@router.post("/pair/challenge", response_model=PairingChallengeResponse)
def create_pairing_challenge(
    body: PairingChallengeRequest,
    request: Request,
    settings: Annotated[Settings, Depends(_require_remote_enabled)],
    pairing: Annotated[PairingManager, Depends(get_pairing_manager)],
) -> PairingChallengeResponse:
    _require_loopback(request)
    challenge = pairing.create_challenge(body.device_name)
    return PairingChallengeResponse(
        challenge_id=challenge.challenge_id,
        code=challenge.code,
        device_name=challenge.device_name,
        scopes=list(challenge.scopes),
        expires_in_seconds=settings.remote_pairing_ttl_seconds,
    )


@router.post("/pair/complete", response_model=PairingCompleteResponse)
def complete_pairing(
    body: PairingCompleteRequest,
    request: Request,
    settings: Annotated[Settings, Depends(_require_remote_enabled)],
    pairing: Annotated[PairingManager, Depends(get_pairing_manager)],
    registry: Annotated[DeviceRegistry, Depends(get_device_registry)],
    limiter: Annotated[SlidingWindowRateLimiter, Depends(get_remote_rate_limiter)],
) -> PairingCompleteResponse:
    peer = request.client.host if request.client else ""
    if not is_private_or_loopback_ip(peer):
        raise HTTPException(403, "Pairing is restricted to private local networks.")
    if not limiter.allow(f"pair:{peer}"):
        raise HTTPException(429, "Too many pairing attempts.")
    challenge = pairing.verify_and_consume(body.challenge_id, body.code)
    if challenge is None:
        raise HTTPException(401, "Invalid or expired pairing challenge.")
    device, raw_token = registry.register_device(challenge.device_name, challenge.scopes)
    return PairingCompleteResponse(
        device_id=device.device_id,
        device_name=device.device_name,
        token=raw_token,
        scopes=list(device.scopes),
    )


@router.get("/devices")
def list_paired_devices(
    request: Request,
    registry: Annotated[DeviceRegistry, Depends(get_device_registry)],
) -> dict:
    _require_loopback(request)
    return {"devices": registry.list_devices()}


@router.delete("/devices/{device_id}")
def revoke_paired_device(
    device_id: str,
    request: Request,
    registry: Annotated[DeviceRegistry, Depends(get_device_registry)],
) -> dict:
    _require_loopback(request)
    if not registry.revoke_device(device_id):
        raise HTTPException(404, "Device not found.")
    return {"device_id": device_id, "revoked": True}


@router.get("/capabilities")
def remote_capabilities(
    request: Request,
    authorization: Annotated[str | None, Header()] = None,
    settings: Settings = Depends(_require_remote_enabled),
    registry: DeviceRegistry = Depends(get_device_registry),
    limiter: SlidingWindowRateLimiter = Depends(get_remote_rate_limiter),
    shared_registry: SharedSourceRegistry = Depends(get_shared_source_registry),
) -> dict:
    device = _authenticate_remote_device("search:read", request, authorization, settings, registry, limiter)
    shared = _shared_entries(settings, shared_registry)
    return {
        "device_id": device.device_id,
        "device_name": device.device_name,
        "read_only": True,
        "modes": ["exact", "keyword", "semantic", "hybrid", "visual", "similar_image"],
        "scopes": list(device.scopes),
        "shared_sources": [{"source_id": sid, "display_name": label} for sid, label, _ in shared],
    }


@router.post("/auth/rotate")
def rotate_device_token(
    request: Request,
    authorization: Annotated[str | None, Header()] = None,
    settings: Settings = Depends(_require_remote_enabled),
    registry: DeviceRegistry = Depends(get_device_registry),
    limiter: SlidingWindowRateLimiter = Depends(get_remote_rate_limiter),
    audit: RemoteAuditLogger = Depends(get_remote_audit_logger),
) -> dict:
    device = _authenticate_remote_device("search:read", request, authorization, settings, registry, limiter)
    rotated = registry.rotate_token(device.device_id, ttl_seconds=settings.remote_token_ttl_seconds)
    if rotated is None:
        raise HTTPException(401, "Unable to rotate revoked or missing device.")
    updated, raw_token = rotated
    audit.record("token_rotated", device_id=updated.device_id)
    return {"device_id": updated.device_id, "token": raw_token, "expires_at": updated.expires_at}


@router.get("/search", response_model=RemoteSearchResponse)
async def remote_search(
    request: Request,
    q: Annotated[str, Query(min_length=1, max_length=500)],
    mode: SearchMode = SearchMode.HYBRID,
    limit: int = Query(default=20, ge=1, le=50),
    offset: int = Query(default=0, ge=0, le=500),
    threshold: float = Query(default=0.45, ge=0, le=1),
    source_id: str | None = Query(default=None, max_length=32),
    authorization: Annotated[str | None, Header()] = None,
    settings: Settings = Depends(_require_remote_enabled),
    registry: DeviceRegistry = Depends(get_device_registry),
    limiter: SlidingWindowRateLimiter = Depends(get_remote_rate_limiter),
    search_service: SearchService = Depends(get_search_service),
    shared_registry: SharedSourceRegistry = Depends(get_shared_source_registry),
) -> RemoteSearchResponse:
    _authenticate_remote_device("search:read", request, authorization, settings, registry, limiter)
    shared = _shared_entries(settings, shared_registry)
    response = await search_service.search(
        SearchRequest(query=q, limit=min((offset + limit) * 2, 100), threshold=threshold, mode=mode)
    )
    items: list[RemoteSearchResultItem] = []
    for result in response.results:
        try:
            resolved = request_path(result.path)
        except HTTPException:
            continue
        matched_source = _find_shared_entry(resolved, shared)
        if matched_source is None:
            continue
        if source_id and matched_source[0] != source_id:
            continue
        file_id = opaque_file_id(resolved)
        file_type = str(result.metadata.get("file_type", "file"))
        can_preview = safe_media_type(resolved) not in {None, DOCX_MIME}
        st = resolved.stat() if resolved.is_file() else None
        content_hash = result.metadata.get("file_hash")
        if not content_hash and st is not None and st.st_size <= settings.remote_max_download_bytes:
            content_hash = _compute_sha256(resolved)
        items.append(
            RemoteSearchResultItem(
                file_id=file_id,
                file_name=result.title or resolved.name,
                file_type=file_type,
                score=float(result.score),
                snippet=result.snippet,
                source_id=matched_source[0],
                size_bytes=st.st_size if st is not None else None,
                modified_at=st.st_mtime if st is not None else None,
                content_sha256=str(content_hash) if content_hash else None,
                match_sources=list(result.metadata.get("match_sources", [])),
                preview_path=f"{settings.api_prefix}/remote/files/{file_id}/preview" if can_preview else None,
                preview_available=can_preview,
                download_available=st is not None and st.st_size <= settings.remote_max_download_bytes,
            )
        )
    paged = items[offset : offset + limit]
    return RemoteSearchResponse(query=response.query, mode=mode, results=paged, count=len(paged))


@router.post("/search/similar", response_model=RemoteSearchResponse)
async def remote_similar_image_search(
    request: Request,
    image: UploadFile = File(...),
    limit: int = Query(default=20, ge=1, le=50),
    threshold: float = Query(default=0.25, ge=0, le=1),
    authorization: Annotated[str | None, Header()] = None,
    settings: Settings = Depends(_require_remote_enabled),
    registry: DeviceRegistry = Depends(get_device_registry),
    limiter: SlidingWindowRateLimiter = Depends(get_remote_rate_limiter),
    search_service: SearchService = Depends(get_search_service),
    shared_registry: SharedSourceRegistry = Depends(get_shared_source_registry),
) -> RemoteSearchResponse:
    _authenticate_remote_device("search:read", request, authorization, settings, registry, limiter)
    payload = await image.read(settings.max_upload_bytes + 1)
    if not payload:
        raise HTTPException(400, "Empty image upload.")
    if len(payload) > settings.max_upload_bytes:
        raise HTTPException(413, "Image exceeds upload size limit.")
    try:
        with Image.open(io.BytesIO(payload)) as probe:
            probe.verify()
    except Exception as exc:
        raise HTTPException(422, "Invalid image file.") from exc
    shared = _shared_entries(settings, shared_registry)
    tmp_path: Path | None = None
    try:
        suffix = Path(image.filename or "query.png").suffix.lower()
        if suffix not in IMAGE_FORMATS:
            suffix = ".png"
        with NamedTemporaryFile(delete=False, suffix=suffix) as tmp:
            tmp.write(payload)
            tmp_path = Path(tmp.name)
        response = await search_service.visual_search_image(tmp_path, limit=min(limit * 2, 100), threshold=threshold)
        items: list[RemoteSearchResultItem] = []
        for result in response.results:
            try:
                resolved = request_path(result.path)
            except HTTPException:
                continue
            matched_source = _find_shared_entry(resolved, shared)
            if matched_source is None:
                continue
            file_id = opaque_file_id(resolved)
            st = resolved.stat() if resolved.is_file() else None
            content_hash = result.metadata.get("file_hash")
            if not content_hash and st is not None and st.st_size <= settings.remote_max_download_bytes:
                content_hash = _compute_sha256(resolved)
            items.append(
                RemoteSearchResultItem(
                    file_id=file_id,
                    file_name=result.title or resolved.name,
                    file_type=str(result.metadata.get("file_type", "image")),
                    score=float(result.score),
                    snippet=result.snippet,
                    source_id=matched_source[0],
                    size_bytes=st.st_size if st is not None else None,
                    modified_at=st.st_mtime if st is not None else None,
                    content_sha256=str(content_hash) if content_hash else None,
                    match_sources=list(result.metadata.get("match_sources", [])),
                    preview_path=f"{settings.api_prefix}/remote/files/{file_id}/preview",
                    preview_available=True,
                    download_available=st is not None and st.st_size <= settings.remote_max_download_bytes,
                )
            )
            if len(items) >= limit:
                break
        return RemoteSearchResponse(query="similar_image", mode=SearchMode.VISUAL, results=items, count=len(items))
    finally:
        if tmp_path is not None:
            tmp_path.unlink(missing_ok=True)


@router.get("/files/{file_id}/metadata")
def remote_file_metadata(
    file_id: str,
    request: Request,
    authorization: Annotated[str | None, Header()] = None,
    settings: Settings = Depends(_require_remote_enabled),
    registry: DeviceRegistry = Depends(get_device_registry),
    limiter: SlidingWindowRateLimiter = Depends(get_remote_rate_limiter),
    indexer: FileIndexingService = Depends(get_indexing_service),
    shared_registry: SharedSourceRegistry = Depends(get_shared_source_registry),
) -> dict:
    _authenticate_remote_device("files:read", request, authorization, settings, registry, limiter)
    shared = _shared_entries(settings, shared_registry)
    target = _resolve_shared_file(file_id, shared, indexer)
    if target is None:
        raise HTTPException(404, "File not found in shared library.")
    check_no_links(target)
    st = target.stat()
    media = safe_media_type(target)
    matched_source = _find_shared_entry(target, shared)
    sha256 = _compute_sha256(target) if st.st_size <= settings.remote_max_download_bytes else None
    return {
        "file_id": file_id,
        "file_name": target.name,
        "source_id": matched_source[0] if matched_source else None,
        "size_bytes": st.st_size,
        "modified_at": st.st_mtime,
        "sha256": sha256,
        "mime_type": media or "application/octet-stream",
        "preview_available": media not in {None, DOCX_MIME},
        "thumbnail_available": target.suffix.lower() in IMAGE_FORMATS,
        "download_available": st.st_size <= settings.remote_max_download_bytes,
    }


@router.get("/files/{file_id}/thumbnail")
def remote_thumbnail(
    file_id: str,
    request: Request,
    authorization: Annotated[str | None, Header()] = None,
    settings: Settings = Depends(_require_remote_enabled),
    registry: DeviceRegistry = Depends(get_device_registry),
    limiter: SlidingWindowRateLimiter = Depends(get_remote_rate_limiter),
    indexer: FileIndexingService = Depends(get_indexing_service),
    shared_registry: SharedSourceRegistry = Depends(get_shared_source_registry),
) -> Response:
    _authenticate_remote_device("preview:read", request, authorization, settings, registry, limiter)
    shared = _shared_entries(settings, shared_registry)
    target = _resolve_shared_file(file_id, shared, indexer)
    if target is None:
        raise HTTPException(404, "File not found in shared library.")
    check_no_links(target)
    if target.suffix.lower() not in IMAGE_FORMATS or not target.is_file():
        raise HTTPException(415, "Thumbnail is only available for shared images.")
    with Image.open(target) as img:
        rgb = img.convert("RGB")
        rgb.thumbnail((256, 256))
        buf = io.BytesIO()
        rgb.save(buf, format="JPEG", quality=80)
        return Response(content=buf.getvalue(), media_type="image/jpeg")


@router.get("/files/{file_id}/preview")
def remote_preview(
    file_id: str,
    request: Request,
    authorization: Annotated[str | None, Header()] = None,
    settings: Settings = Depends(_require_remote_enabled),
    registry: DeviceRegistry = Depends(get_device_registry),
    limiter: SlidingWindowRateLimiter = Depends(get_remote_rate_limiter),
    indexer: FileIndexingService = Depends(get_indexing_service),
    shared_registry: SharedSourceRegistry = Depends(get_shared_source_registry),
) -> FileResponse:
    _authenticate_remote_device("preview:read", request, authorization, settings, registry, limiter)
    shared = _shared_entries(settings, shared_registry)
    if not shared:
        raise HTTPException(403, "No folders are shared for remote access.")
    target = _resolve_shared_file(file_id, shared, indexer)
    if target is None:
        raise HTTPException(404, "File not found in shared library.")
    check_no_links(target)
    if not target.is_file():
        raise HTTPException(404, "The source file is unavailable.")
    media_type = safe_media_type(target)
    if media_type is None or media_type == DOCX_MIME:
        raise HTTPException(415, "This file type has no remote preview.")
    return FileResponse(
        path=target,
        media_type=media_type,
        filename=target.name,
        content_disposition_type="inline",
    )


@router.get("/files/{file_id}/download")
def remote_download(
    file_id: str,
    request: Request,
    authorization: Annotated[str | None, Header()] = None,
    settings: Settings = Depends(_require_remote_enabled),
    registry: DeviceRegistry = Depends(get_device_registry),
    limiter: SlidingWindowRateLimiter = Depends(get_remote_rate_limiter),
    indexer: FileIndexingService = Depends(get_indexing_service),
    shared_registry: SharedSourceRegistry = Depends(get_shared_source_registry),
) -> FileResponse:
    _authenticate_remote_device("files:download", request, authorization, settings, registry, limiter)
    shared = _shared_entries(settings, shared_registry)
    target = _resolve_shared_file(file_id, shared, indexer)
    if target is None:
        raise HTTPException(404, "File not found in shared library.")
    check_no_links(target)
    if not target.is_file():
        raise HTTPException(404, "The source file is unavailable.")
    st = target.stat()
    if st.st_size > settings.remote_max_download_bytes:
        raise HTTPException(413, "File exceeds remote download size limit.")
    media_type = safe_media_type(target) or "application/octet-stream"
    file_hash = _compute_sha256(target)
    return FileResponse(
        path=target,
        media_type=media_type,
        filename=target.name,
        content_disposition_type="attachment",
        headers={
            "X-Content-SHA256": file_hash,
            "X-Source-Modified-At": str(st.st_mtime),
        },
    )
