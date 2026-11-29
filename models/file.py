from datetime import datetime
from enum import Enum
from pathlib import Path
from typing import Any, Literal

from pydantic import BaseModel, Field


class FileType(str, Enum):
    IMAGE = "image"
    VIDEO = "video"
    DOCUMENT = "document"
    OTHER = "other"


class IndexedFile(BaseModel):
    path: Path
    file_type: FileType = FileType.OTHER
    size_bytes: int | None = Field(default=None, ge=0)
    content_hash: str | None = None


class LibraryFile(BaseModel):
    path: Path
    file_name: str
    file_type: str
    indexed: bool = True
    size_bytes: int | None = Field(default=None, ge=0)
    modified_at: datetime | None = None
    metadata: dict[str, Any] = Field(default_factory=dict)


class FileListResponse(BaseModel):
    files: list[LibraryFile]
    count: int = Field(ge=0)


class FileUploadResponse(BaseModel):
    status: Literal["indexed"] = "indexed"
    file: LibraryFile


class FileRemovalResponse(BaseModel):
    path: Path
    removed_from_index: Literal[True] = True
    source_deleted: Literal[False] = False
