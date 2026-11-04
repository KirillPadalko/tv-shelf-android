"""Адаптер TMDB API v3. Ключ передаётся заголовком Authorization и не попадает в URL и логи."""

from typing import Any, Literal

import httpx

from app.catalog.base import CatalogEntry, CatalogError, CatalogUnavailable, RatingData
from app.domain.types import MediaType

BASE_URL = "https://api.themoviedb.org/3"
ANIMATION_GENRE_ID = 16
MIN_VOTES_FOR_RATING = 10
POSTER_SIZE = "w500"
BACKDROP_SIZE = "w1280"
MAX_SEARCH_RESULTS = 8


class TmdbCatalogProvider:
    name = "tmdb"
    is_demo = False

    def __init__(
        self,
        api_key: str,
        language: str = "ru-RU",
        image_base_url: str = "https://image.tmdb.org/t/p/",
        client: httpx.Client | None = None,
        timeout: float = 10.0,
    ) -> None:
        self._language = language
        self._image_base = image_base_url.rstrip("/") + "/"
        self._client = client or httpx.Client(timeout=timeout)
        self._headers = {"Authorization": f"Bearer {api_key}", "accept": "application/json"}

    # ----------------------------------------------------------------- public
    def search(self, title: str, year: int | None, media_type: MediaType) -> list[CatalogEntry]:
        kinds = {
            MediaType.MOVIE: ["movie"],
            MediaType.TV: ["tv"],
            MediaType.ANIMATION: ["movie", "tv"],
        }[media_type]
        entries: list[CatalogEntry] = []
        for kind in kinds:
            data = self._get(f"/search/{kind}", {"query": title, "language": self._language})
            for raw in data.get("results", [])[:MAX_SEARCH_RESULTS]:
                entries.append(self._parse(kind, raw))
        return entries

    def details(self, source_id: str, media_type: MediaType) -> CatalogEntry:
        kind, _, raw_id = source_id.partition(":")
        if kind not in ("movie", "tv") or not raw_id.isdigit():
            raise CatalogError(f"invalid TMDB source id: {source_id!r}")
        data = self._get(
            f"/{kind}/{raw_id}", {"language": self._language, "append_to_response": "external_ids"}
        )
        return self._parse(kind, data)

    def image_url(self, path: str | None, kind: Literal["poster", "backdrop"]) -> str | None:
        if not path:
            return None
        size = POSTER_SIZE if kind == "poster" else BACKDROP_SIZE
        return f"{self._image_base}{size}{path}"

    # --------------------------------------------------------------- internals
    def _get(self, path: str, params: dict[str, Any]) -> dict[str, Any]:
        try:
            resp = self._client.get(BASE_URL + path, params=params, headers=self._headers)
        except httpx.TimeoutException as exc:
            raise CatalogUnavailable("TMDB request timed out") from exc
        except httpx.HTTPError as exc:
            raise CatalogUnavailable(f"TMDB transport error: {type(exc).__name__}") from exc
        if resp.status_code == 429 or resp.status_code >= 500:
            raise CatalogUnavailable(f"TMDB unavailable: HTTP {resp.status_code}")
        if resp.status_code in (401, 403):
            raise CatalogError("TMDB rejected the API key")
        if resp.status_code == 404:
            raise CatalogError("TMDB item not found")
        if resp.status_code >= 400:
            raise CatalogError(f"TMDB error: HTTP {resp.status_code}")
        try:
            return resp.json()
        except ValueError as exc:
            raise CatalogUnavailable("TMDB returned invalid JSON") from exc

    @staticmethod
    def _parse(kind: str, raw: dict[str, Any]) -> CatalogEntry:
        genre_names: list[str] = []
        genre_ids: set[int] = set()
        for g in raw.get("genres", []):
            genre_ids.add(g["id"])
            genre_names.append(g["name"])
        genre_ids.update(raw.get("genre_ids", []))

        is_tv = kind == "tv"
        title = raw.get("name" if is_tv else "title") or ""
        original = raw.get("original_name" if is_tv else "original_title")
        date = raw.get("first_air_date" if is_tv else "release_date") or ""
        year = int(date[:4]) if date[:4].isdigit() else None

        if ANIMATION_GENRE_ID in genre_ids:
            media_type = MediaType.ANIMATION
        else:
            media_type = MediaType.TV if is_tv else MediaType.MOVIE

        runtime = raw.get("runtime")
        if runtime is None and is_tv and raw.get("episode_run_time"):
            runtime = raw["episode_run_time"][0]

        countries = [c["iso_3166_1"] for c in raw.get("production_countries", [])]
        countries = countries or list(raw.get("origin_country", []))

        external: dict[str, str] = {"tmdb": str(raw.get("id"))}
        ext = raw.get("external_ids") or {}
        imdb = raw.get("imdb_id") or ext.get("imdb_id")
        if imdb:
            external["imdb"] = imdb

        ratings: tuple[RatingData, ...] = ()
        votes = raw.get("vote_count") or 0
        avg = raw.get("vote_average") or 0
        if avg > 0 and votes >= MIN_VOTES_FOR_RATING:
            ratings = (RatingData("tmdb", float(avg), 10.0, int(votes)),)

        return CatalogEntry(
            source="tmdb",
            source_id=f"{kind}:{raw['id']}",
            media_type=media_type,
            title=title,
            original_title=original if original and original != title else original,
            release_year=year,
            overview=raw.get("overview") or None,
            poster_path=raw.get("poster_path"),
            backdrop_path=raw.get("backdrop_path"),
            genres=tuple(genre_names),
            runtime=runtime or None,
            countries=tuple(countries),
            external_ids=external,
            verified=True,
            ratings=ratings,
        )
