from enum import Enum
from pathlib import Path
from typing import Annotated, Any

from pydantic import BaseModel, Field, StringConstraints, field_validator


class SearchMode(str, Enum):
    EXACT = "exact"
    KEYWORD = "keyword"
    HYBRID = "hybrid"
    SEMANTIC = "semantic"


SearchQuery = Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=500)]
SEARCH_FILE_TYPES = {"image", "video", "document", "text", "pdf", "docx", "other"}


class SearchRequest(BaseModel):
    query: SearchQuery
    limit: int = Field(default=10, ge=1, le=100)
    threshold: float = Field(default=0.45, ge=0, le=1)
    mode: SearchMode = SearchMode.HYBRID
    file_types: list[str] = Field(default_factory=list, max_length=len(SEARCH_FILE_TYPES))

    @field_validator("file_types")
    @classmethod
    def validate_file_types(cls, values: list[str]) -> list[str]:
        normalized = [value.lower() for value in values]
        if not set(normalized) <= SEARCH_FILE_TYPES:
            raise ValueError("Unsupported file type filter.")
        return normalized


class SearchResult(BaseModel):
    path: Path
    score: float = Field(..., ge=0)
    title: str | None = None
    snippet: str | None = None
    metadata: dict[str, Any] = Field(default_factory=dict)


class SearchResponse(BaseModel):
    query: str
    results: list[SearchResult]
    count: int = Field(..., ge=0)
    warnings: list[str] = Field(default_factory=list)
