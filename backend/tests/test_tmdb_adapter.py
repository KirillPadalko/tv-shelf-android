"""Адаптер TMDB на подготовленных ответах (httpx.MockTransport).

Это проверка разбора и обработки ошибок на сконструированных данных формата TMDB v3;
она не заменяет проверку на живом API.
"""

import httpx
import pytest

from app.catalog.base import CatalogError, CatalogUnavailable
from app.catalog.tmdb import TmdbCatalogProvider
from app.domain.matching import best_match
from app.domain.types import MediaType

SEARCH_MOVIE = {
    "results": [
        {
            "id": 603,
            "title": "Матрица",
            "original_title": "The Matrix",
            "release_date": "1999-03-30",
            "poster_path": "/matrix.jpg",
            "genre_ids": [28, 878],
            "vote_average": 8.2,
            "vote_count": 25000,
        }
    ]
}
DETAILS_MOVIE = {
    **SEARCH_MOVIE["results"][0],
    "overview": "Хакер узнаёт правду.",
    "backdrop_path": "/bg.jpg",
    "genres": [{"id": 28, "name": "боевик"}, {"id": 878, "name": "фантастика"}],
    "runtime": 136,
    "production_countries": [{"iso_3166_1": "US", "name": "United States"}],
    "imdb_id": "tt0133093",
}
DETAILS_ANIME_TV = {
    "id": 30991,
    "name": "Cowboy Bebop",
    "original_name": "カウボーイビバップ",
    "first_air_date": "1998-10-24",
    "genres": [{"id": 16, "name": "мультфильм"}],
    "episode_run_time": [24],
    "origin_country": ["JP"],
    "vote_average": 8.7,
    "vote_count": 5,
}


def provider(handler, **kw) -> TmdbCatalogProvider:
    client = httpx.Client(transport=httpx.MockTransport(handler))
    return TmdbCatalogProvider(api_key="secret-token", client=client, **kw)


def test_search_parses_and_matches_by_original_title():
    seen = {}

    def handler(request: httpx.Request) -> httpx.Response:
        seen["auth"] = request.headers["authorization"]
        seen["url"] = str(request.url)
        return httpx.Response(200, json=SEARCH_MOVIE)

    found = provider(handler).search("The Matrix", 1999, MediaType.MOVIE)
    assert seen["auth"] == "Bearer secret-token"
    assert "secret-token" not in seen["url"]  # ключ не в URL
    assert "language=ru-RU" in seen["url"]
    assert found[0].source_id == "movie:603" and found[0].release_year == 1999
    # сопоставление идёт и по локализованному, и по оригинальному названию
    assert best_match("The Matrix", 1999, MediaType.MOVIE, found).entry is found[0]
    assert best_match("Матрица", 1999, MediaType.MOVIE, found).entry is found[0]


def test_details_maps_fields_ratings_and_external_ids():
    entry = provider(lambda r: httpx.Response(200, json=DETAILS_MOVIE)).details(
        "movie:603", MediaType.MOVIE
    )
    assert entry.verified and entry.runtime == 136 and entry.countries == ("US",)
    assert entry.genres == ("боевик", "фантастика")
    assert entry.external_ids == {"tmdb": "603", "imdb": "tt0133093"}
    rating = entry.ratings[0]
    assert (rating.source, rating.value, rating.scale_max, rating.votes) == (
        "tmdb",
        8.2,
        10.0,
        25000,
    )


def test_animation_is_detected_by_genre_id_and_tv_runtime_used():
    entry = provider(lambda r: httpx.Response(200, json=DETAILS_ANIME_TV)).details(
        "tv:30991", MediaType.TV
    )
    assert entry.media_type == MediaType.ANIMATION
    assert entry.runtime == 24 and entry.countries == ("JP",)
    assert entry.ratings == ()  # мало голосов — рейтинг не показываем


def test_animation_search_queries_movie_and_tv():
    paths = []

    def handler(request: httpx.Request) -> httpx.Response:
        paths.append(request.url.path)
        return httpx.Response(200, json={"results": []})

    assert provider(handler).search("X", None, MediaType.ANIMATION) == []
    assert paths == ["/3/search/movie", "/3/search/tv"]


def test_image_urls_are_built_from_relative_paths():
    p = provider(lambda r: httpx.Response(200, json={}))
    assert p.image_url("/a.jpg", "poster") == "https://image.tmdb.org/t/p/w500/a.jpg"
    assert p.image_url("/a.jpg", "backdrop") == "https://image.tmdb.org/t/p/w1280/a.jpg"
    assert p.image_url(None, "poster") is None


@pytest.mark.parametrize("status", [429, 500, 503])
def test_server_side_failures_are_unavailable(status):
    with pytest.raises(CatalogUnavailable):
        provider(lambda r: httpx.Response(status)).search("X", None, MediaType.MOVIE)


@pytest.mark.parametrize("status", [401, 404, 422])
def test_client_errors_are_catalog_errors(status):
    with pytest.raises(CatalogError) as exc:
        provider(lambda r: httpx.Response(status)).details("movie:1", MediaType.MOVIE)
    assert not isinstance(exc.value, CatalogUnavailable)


def test_timeout_and_garbage_are_unavailable():
    def boom(request):
        raise httpx.ReadTimeout("slow")

    with pytest.raises(CatalogUnavailable):
        provider(boom).search("X", None, MediaType.MOVIE)
    with pytest.raises(CatalogUnavailable):
        provider(lambda r: httpx.Response(200, content=b"<html>")).search(
            "X", None, MediaType.MOVIE
        )


@pytest.mark.parametrize("bad", ["603", "movie:abc", "person:1", ""])
def test_details_rejects_foreign_identifiers(bad):
    with pytest.raises(CatalogError):
        provider(lambda r: httpx.Response(200, json={})).details(bad, MediaType.MOVIE)
