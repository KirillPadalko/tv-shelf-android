from datetime import datetime
from typing import Annotated
from uuid import UUID

from pydantic import BaseModel, ConfigDict, Field, StringConstraints

from app.domain.types import (
    AddedBy,
    DataOrigin,
    JobStatus,
    MediaType,
    Operation,
    Reliability,
    RevisionOp,
    WatchStatus,
)


class Page[T](BaseModel):
    items: list[T]
    next_cursor: str | None = None


class RatingOut(BaseModel):
    model_config = ConfigDict(from_attributes=True)

    source: str
    value: float
    scale_max: float
    votes: int | None
    fetched_at: datetime
    reliability: Reliability


class MediaItemOut(BaseModel):
    id: UUID
    source: str
    source_id: str
    media_type: MediaType
    title: str
    original_title: str | None
    release_year: int | None
    overview: str | None
    poster_url: str | None
    backdrop_url: str | None
    genres: list[str]
    runtime: int | None
    countries: list[str]
    verified: bool
    is_demo: bool
    ratings: list[RatingOut]


class CollectionItemOut(BaseModel):
    id: UUID
    media: MediaItemOut
    sort_order: int
    watch_status: WatchStatus
    is_pinned: bool
    is_excluded: bool
    relevance_reason: str | None
    added_by: AddedBy


class CollectionSummary(BaseModel):
    id: UUID
    title: str
    description: str
    is_pinned: bool
    sort_order: int
    data_origin: DataOrigin
    is_demo: bool
    item_count: int
    watched_count: int
    cover_posters: list[str]
    version: int
    updated_at: datetime


class CollectionDetail(CollectionSummary):
    original_prompt: str
    current_prompt: str
    items: list[CollectionItemOut]


NonEmpty = Annotated[str, StringConstraints(strip_whitespace=True, min_length=1)]


class CollectionPatch(BaseModel):
    model_config = ConfigDict(extra="forbid")

    title: (
        Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=200)]
        | None
    ) = None
    description: (
        Annotated[str, StringConstraints(strip_whitespace=True, max_length=2000)] | None
    ) = None
    is_pinned: bool | None = None


class ItemPatch(BaseModel):
    model_config = ConfigDict(extra="forbid")

    watch_status: WatchStatus | None = None
    is_pinned: bool | None = None
    is_excluded: bool | None = None


class AddItemBody(BaseModel):
    model_config = ConfigDict(extra="forbid")

    media_item_id: UUID


class ReorderBody(BaseModel):
    model_config = ConfigDict(extra="forbid")

    ids: Annotated[list[UUID], Field(min_length=1, max_length=500)]


class GenerationRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")

    operation: Operation
    collection_id: UUID | None = None
    prompt: Annotated[str, StringConstraints(strip_whitespace=True, max_length=1000)] = ""
    count: Annotated[int, Field(ge=1, le=100)] | None = None
    media_types: Annotated[list[MediaType], Field(max_length=3)] = Field(default_factory=list)
    year_from: Annotated[int, Field(ge=1888, le=2100)] | None = None
    year_to: Annotated[int, Field(ge=1888, le=2100)] | None = None
    constraints: Annotated[str, StringConstraints(strip_whitespace=True, max_length=500)] | None = (
        None
    )


class SuggestionRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")

    operation: Operation = Operation.CREATE
    collection_id: UUID | None = None
    query: Annotated[str, StringConstraints(strip_whitespace=True, max_length=500)] = ""
    count: Annotated[int, Field(ge=1, le=6)] = 5


class SuggestionsOut(BaseModel):
    suggestions: list[str]
    is_demo: bool


class GenerationOut(BaseModel):
    id: UUID
    status: JobStatus
    operation: Operation
    collection_id: UUID | None
    error_code: str | None
    error_message: str | None
    preview: dict | None
    created_at: datetime
    updated_at: datetime


class ApplyBody(BaseModel):
    model_config = ConfigDict(extra="forbid")

    # Существующие элементы, удаление которых пользователь подтвердил (id элементов коллекции).
    accepted_removals: list[UUID] = Field(default_factory=list)
    # Добавляемые произведения, которые пользователь убрал из предпросмотра ("source:source_id").
    exclude_added: list[str] = Field(default_factory=list)


class RevisionOut(BaseModel):
    model_config = ConfigDict(from_attributes=True)

    id: UUID
    revision_number: int
    operation: RevisionOp
    prompt: str | None
    changes: dict
    created_at: datetime


class ConfigOut(BaseModel):
    app_name: str
    is_demo: bool
    llm_provider: str
    catalog_provider: str
    max_items: int
    metadata_language: str


class HealthOut(BaseModel):
    status: str
    app_name: str
    is_demo: bool
