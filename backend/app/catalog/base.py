from dataclasses import dataclass, field
from typing import Literal, Protocol

from app.domain.types import MediaType


class CatalogError(Exception):
    """Ошибка внешнего каталога."""


class CatalogUnavailable(CatalogError):
    """Каталог недоступен (сеть, таймаут, 5xx, лимиты)."""


@dataclass(frozen=True)
class RatingData:
    source: str
    value: float
    scale_max: float
    votes: int | None = None


@dataclass(frozen=True)
class CatalogEntry:
    """Запись каталога. Пути изображений — относительные, не готовые URL."""

    source: str
    source_id: str
    media_type: MediaType
    title: str
    original_title: str | None
    release_year: int | None
    overview: str | None = None
    poster_path: str | None = None
    backdrop_path: str | None = None
    genres: tuple[str, ...] = ()
    runtime: int | None = None
    countries: tuple[str, ...] = ()
    external_ids: dict[str, str] = field(default_factory=dict)
    verified: bool = False
    ratings: tuple[RatingData, ...] = ()


class MovieCatalogProvider(Protocol):
    name: str
    is_demo: bool

    def search(self, title: str, year: int | None, media_type: MediaType) -> list[CatalogEntry]:
        """Поиск кандидатов. Пустой список — ничего не найдено; CatalogUnavailable — сбой."""

    def details(self, source_id: str, media_type: MediaType) -> CatalogEntry:
        """Подробности по идентификатору каталога."""

    def image_url(self, path: str | None, kind: Literal["poster", "backdrop"]) -> str | None:
        """Полный URL изображения из относительного пути; None, если пути нет."""
