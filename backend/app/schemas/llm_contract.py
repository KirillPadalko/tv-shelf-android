"""Контракт ответа LLM. Всё, что не описано здесь, отбрасывается (extra="forbid")."""

from typing import Annotated, Self

from pydantic import BaseModel, ConfigDict, Field, StringConstraints, model_validator

from app.domain.types import MediaType

ShortText = Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=300)]
Tag = Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=60)]
Year = Annotated[int, Field(ge=1888, le=2100)]


class Criteria(BaseModel):
    model_config = ConfigDict(extra="forbid")

    media_types: list[MediaType] = Field(default_factory=list, max_length=3)
    year_from: Year | None = None
    year_to: Year | None = None
    moods: list[Tag] = Field(default_factory=list, max_length=12)
    themes: list[Tag] = Field(default_factory=list, max_length=12)
    excluded_traits: list[Tag] = Field(default_factory=list, max_length=12)

    @model_validator(mode="after")
    def _years_ordered(self) -> Self:
        if self.year_from and self.year_to and self.year_from > self.year_to:
            raise ValueError("year_from must not exceed year_to")
        return self


class LlmItem(BaseModel):
    model_config = ConfigDict(extra="forbid")

    title: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=200)]
    year: Year
    media_type: MediaType
    relevance_reason: ShortText
    position: Annotated[int, Field(ge=1, le=200)]


class LlmRemoval(BaseModel):
    """Предложение убрать существующее произведение (только для refine/rebuild)."""

    model_config = ConfigDict(extra="forbid")

    title: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=200)]
    year: Year
    reason: ShortText


class LlmResult(BaseModel):
    model_config = ConfigDict(extra="forbid")

    collection_title: Annotated[
        str, StringConstraints(strip_whitespace=True, min_length=1, max_length=80)
    ]
    description: Annotated[
        str, StringConstraints(strip_whitespace=True, min_length=1, max_length=300)
    ]
    interpreted_criteria: Criteria
    items: list[LlmItem] = Field(min_length=1, max_length=100)
    removals: list[LlmRemoval] = Field(default_factory=list, max_length=100)

    @model_validator(mode="after")
    def _positions_unique(self) -> Self:
        positions = [i.position for i in self.items]
        if len(set(positions)) != len(positions):
            raise ValueError("item positions must be unique")
        return self
