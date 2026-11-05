"""Каталог-«прокси» для режима без ключа TMDB: принимает произведения LLM как есть.

Ничего не подтверждает: записи помечены `verified=False`, у них нет постеров, рейтингов и
синопсисов. Это временный режим, чтобы реальная LLM работала до подключения настоящего каталога.
Коллекции в этом режиме помечаются как непроверенные (демо-метка в интерфейсе).
"""

import hashlib
from collections import OrderedDict
from typing import Literal

from app.catalog.base import CatalogEntry, CatalogError
from app.domain.matching import normalize_title
from app.domain.types import MediaType

_CACHE_LIMIT = 2000


class UnverifiedCatalogProvider:
    name = "llm"
    is_demo = True

    def __init__(self) -> None:
        # search() и details() вызываются подряд для одного кандидата: запись живёт в памяти.
        self._cache: OrderedDict[str, CatalogEntry] = OrderedDict()

    @staticmethod
    def _source_id(title: str, year: int | None, media_type: MediaType) -> str:
        raw = f"{normalize_title(title)}|{year or ''}|{media_type.value}"
        return "u-" + hashlib.sha1(raw.encode()).hexdigest()[:16]

    def search(self, title: str, year: int | None, media_type: MediaType) -> list[CatalogEntry]:
        entry = CatalogEntry(
            source=self.name,
            source_id=self._source_id(title, year, media_type),
            media_type=media_type,
            title=title.strip(),
            original_title=None,
            release_year=year,
            verified=False,
        )
        self._cache[entry.source_id] = entry
        while len(self._cache) > _CACHE_LIMIT:
            self._cache.popitem(last=False)
        return [entry]

    def details(self, source_id: str, media_type: MediaType) -> CatalogEntry:
        try:
            return self._cache[source_id]
        except KeyError:
            raise CatalogError(f"unverified item not found: {source_id}") from None

    def image_url(self, path: str | None, kind: Literal["poster", "backdrop"]) -> str | None:
        return None
