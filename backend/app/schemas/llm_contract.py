"""Контракт ответа LLM (формат DeepSeek Recommendation Engine).

Модель обязана вернуть только перечисленные ниже поля. Лишние поля (например, рейтинги, id
каталогов, ссылки) молча отбрасываются и никогда не сохраняются: факты берутся только из каталога.
Слишком длинные тексты усекаются, а не отвергаются — иначе ответ из-за лишнего слова пропадал бы.
"""

from dataclasses import dataclass
from typing import Annotated, Literal, Self

from pydantic import (
    BaseModel,
    BeforeValidator,
    ConfigDict,
    Field,
    StringConstraints,
    model_validator,
)

from app.domain.types import MediaType


def _trim(limit: int):
    def apply(value):
        if isinstance(value, str):
            return value.strip()[:limit]
        return value

    return BeforeValidator(apply)


def _text(limit: int):
    return Annotated[str, _trim(limit), StringConstraints(min_length=1)]


ShortText = _text(300)
Tag = _text(60)
Year = Annotated[int, Field(ge=1888, le=2100)]
ResultStatus = Literal["success", "partial", "insufficient_candidates"]


class Criteria(BaseModel):
    """Как модель поняла ограничения; по годам и типам сервер дополнительно проверяет результат."""

    model_config = ConfigDict(extra="ignore")

    media_types: list[MediaType] = Field(default_factory=list, max_length=3)
    year_from: Year | None = None
    year_to: Year | None = None
    moods: list[Tag] = Field(default_factory=list, max_length=12)
    themes: list[Tag] = Field(default_factory=list, max_length=12)
    excluded_traits: list[Tag] = Field(default_factory=list, max_length=12)

    @model_validator(mode="after")
    def _years_ordered(self) -> Self:
        if self.year_from and self.year_to and self.year_from > self.year_to:
            # Путаница модели с порядком лет не повод отвергать ответ: меняем местами.
            self.year_from, self.year_to = self.year_to, self.year_from
        return self


class CollectionMeta(BaseModel):
    model_config = ConfigDict(extra="ignore")

    title: _text(80)
    description: _text(300)
    mood: _text(200) | None = None
    interpretation: _text(400) | None = None


class Recommendation(BaseModel):
    model_config = ConfigDict(extra="ignore")

    title: _text(200)
    original_title: _text(200) | None = None
    release_year: Year | None = None
    media_type: MediaType
    relevance_score: Annotated[int, Field(ge=0, le=100)] | None = None
    reason: ShortText
    match_tags: list[Tag] = Field(default_factory=list, max_length=8)


class LlmRemoval(BaseModel):
    """Предложение убрать существующее произведение (только для refine/rebuild)."""

    model_config = ConfigDict(extra="ignore")

    title: _text(200)
    year: Year | None = None
    reason: ShortText


@dataclass(frozen=True)
class LlmItem:
    """Рекомендация в виде, удобном пайплайну (порядок уже учтён)."""

    title: str
    original_title: str | None
    year: int | None
    media_type: MediaType
    relevance_reason: str
    position: int


class LlmResult(BaseModel):
    model_config = ConfigDict(extra="ignore")

    collection: CollectionMeta
    recommendations: list[Recommendation] = Field(default_factory=list, max_length=100)
    interpreted_criteria: Criteria = Field(default_factory=Criteria)
    removals: list[LlmRemoval] = Field(default_factory=list, max_length=100)
    collection_notes: _text(500) | None = None
    result_status: ResultStatus = "success"

    @model_validator(mode="after")
    def _non_empty_unless_insufficient(self) -> Self:
        if not self.recommendations and self.result_status != "insufficient_candidates":
            raise ValueError(
                "recommendations is empty but result_status is not insufficient_candidates"
            )
        return self

    @property
    def collection_title(self) -> str:
        return self.collection.title

    @property
    def description(self) -> str:
        return self.collection.description

    @property
    def items(self) -> list[LlmItem]:
        """Рекомендации по убыванию соответствия; без оценок — в порядке ответа."""
        indexed = list(enumerate(self.recommendations))
        indexed.sort(
            key=lambda p: (
                -(p[1].relevance_score if p[1].relevance_score is not None else -1),
                p[0],
            )
        )
        if all(r.relevance_score is None for r in self.recommendations):
            indexed.sort(key=lambda p: p[0])
        return [
            LlmItem(r.title, r.original_title, r.release_year, r.media_type, r.reason, pos + 1)
            for pos, (_, r) in enumerate(indexed)
        ]


class SuggestionsResult(BaseModel):
    """Ответ модели на запрос подсказок. Лишние поля игнорируются."""

    model_config = ConfigDict(extra="ignore")

    suggestions: list[str]

    @model_validator(mode="after")
    def _clean(self) -> Self:
        seen: set[str] = set()
        cleaned: list[str] = []
        for raw in self.suggestions:
            text = " ".join(str(raw).split()).strip(' "«»')[:120]
            key = text.lower()
            if text and key not in seen:
                seen.add(key)
                cleaned.append(text)
        self.suggestions = cleaned
        return self
