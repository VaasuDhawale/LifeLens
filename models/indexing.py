from enum import Enum
from pathlib import Path
from typing import Literal

from pydantic import BaseModel, Field, field_validator


class IndexingState(str, Enum):
    IDLE = "idle"
    RUNNING = "running"
    PAUSED = "paused"
    ERROR = "error"


class IndexPathRequest(BaseModel):
    path: Path = Field(..., description="Local file or directory path to index.")
    recursive: bool = True

    @field_validator("path", mode="before")
    @classmethod
    def validate_path_length(cls, value: object) -> object:
        if isinstance(value, str) and (not value.strip() or len(value) > 4096):
            raise ValueError("Enter a local path of at most 4096 characters.")
        return value


class IndexingStatusResponse(BaseModel):
    state: IndexingState
    indexed_files: int = Field(default=0, ge=0)
    pending_files: int = Field(default=0, ge=0)
    index_location: Path


class IndexedBatchCounts(BaseModel):
    scanned_files: int = Field(ge=0)
    indexed_files: int = Field(ge=0)
    skipped_files: int = Field(ge=0)
    failed_files: int = Field(ge=0)


class IndexPathResponse(BaseModel):
    status: Literal["completed"] = "completed"
    summary: IndexedBatchCounts
