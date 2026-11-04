import re
from typing import Literal

from app.catalog.base import CatalogEntry, CatalogError
from app.catalog.demo_data import DEMO_TITLES, DemoTitle
from app.domain.matching import normalize_title, title_similarity
from app.domain.types import MediaType


def _slug(title: DemoTitle) -> str:
    base = re.sub(r"[^a-z0-9]+", "-", normalize_title(title.title)).strip("-")
    return f"{base}-{title.year}"


def _to_entry(title: DemoTitle) -> CatalogEntry:
    return CatalogEntry(
        source="demo",
        source_id=_slug(title),
        media_type=title.media_type,
        title=title.title,
        original_title=title.original_title,
        release_year=title.year,
        genres=title.genres,
        verified=False,  # демо-запись не подтверждена внешним каталогом
    )


class DemoCatalogProvider:
    """Каталог из встроенного набора. Не подтверждает ничего внешнего: verified=False."""

    name = "demo"
    is_demo = True

    def __init__(self) -> None:
        self._entries = [_to_entry(t) for t in DEMO_TITLES]
        self._by_id = {e.source_id: e for e in self._entries}

    def search(self, title: str, year: int | None, media_type: MediaType) -> list[CatalogEntry]:
        return [
            e
            for e in self._entries
            if title_similarity(title, [e.title, e.original_title or ""]) >= 0.8
        ]

    def details(self, source_id: str, media_type: MediaType) -> CatalogEntry:
        try:
            return self._by_id[source_id]
        except KeyError:
            raise CatalogError(f"demo item not found: {source_id}") from None

    def image_url(self, path: str | None, kind: Literal["poster", "backdrop"]) -> str | None:
        return None  # у демо-записей нет изображений
