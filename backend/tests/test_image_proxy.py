"""Прокси картинок TMDB: белый список, кэш, заголовки, публичность маршрута."""

import httpx
import pytest

from app.config import Settings
from app.main import build_catalog
from app.services.images import ImageNotFound, ImageProxy, ImageUnavailable

JPEG = b"\xff\xd8\xff\xe0fakejpegbytes"


def proxy(handler, **kw) -> ImageProxy:
    return ImageProxy(
        "https://image.tmdb.org/t/p/",
        client=httpx.Client(transport=httpx.MockTransport(handler)),
        **kw,
    )


def ok(request: httpx.Request) -> httpx.Response:
    return httpx.Response(200, content=JPEG, headers={"content-type": "image/jpeg"})


def test_fetches_from_the_configured_upstream_and_caches():
    calls = []

    def handler(request: httpx.Request) -> httpx.Response:
        calls.append(str(request.url))
        return ok(request)

    p = proxy(handler)
    first = p.get("w500", "abcDEF123.jpg")
    second = p.get("w500", "abcDEF123.jpg")
    assert first.content == JPEG and first.content_type == "image/jpeg"
    assert calls == ["https://image.tmdb.org/t/p/w500/abcDEF123.jpg"]  # второй раз — из кэша
    assert second is first


@pytest.mark.parametrize(
    "size, name",
    [
        ("w9999", "abcde.jpg"),  # размер не из белого списка
        ("w500", "../../etc/passwd"),  # обход пути
        ("w500", "abc/def.jpg"),
        ("w500", "a.jpg"),  # слишком короткое имя
        ("w500", "abcde.exe"),
        ("w500", "abcde.jpg?x=http://evil"),
        ("https:", "abcde.jpg"),
    ],
)
def test_only_whitelisted_tmdb_images_can_be_requested(size, name):
    def must_not_be_called(request):
        raise AssertionError("запрос не должен уходить к upstream")

    with pytest.raises(ImageNotFound):
        proxy(must_not_be_called).get(size, name)


def test_upstream_failures_are_mapped():
    with pytest.raises(ImageNotFound):
        proxy(lambda r: httpx.Response(404)).get("w500", "abcde.jpg")
    for resp in (httpx.Response(500), httpx.Response(200, text="<html>blocked</html>")):
        with pytest.raises(ImageUnavailable):
            proxy(lambda r, x=resp: x).get("w500", "abcde.jpg")

    def boom(request):
        raise httpx.ConnectError("blocked")

    with pytest.raises(ImageUnavailable):
        proxy(boom).get("w500", "abcde.jpg")


def test_cache_is_bounded_and_evicts_oldest():
    calls = []

    def handler(request: httpx.Request) -> httpx.Response:
        calls.append(request.url.path)
        return ok(request)

    p = proxy(handler, cache_bytes=len(JPEG) * 2)
    for name in ("aaaaa.jpg", "bbbbb.jpg", "ccccc.jpg"):
        p.get("w500", name)
    p.get("w500", "ccccc.jpg")  # в кэше
    p.get("w500", "aaaaa.jpg")  # вытеснена — снова к upstream
    assert calls.count("/t/p/w500/aaaaa.jpg") == 2 and calls.count("/t/p/w500/ccccc.jpg") == 1


def test_endpoint_is_public_and_sets_long_cache_headers(make_client, llm, catalog):
    client = make_client(llm, catalog, access_token="s3cret")  # токен включён
    client.app.state.container.images = proxy(ok)
    r = client.get("/images/w500/abcde.jpg")  # без X-Access-Token
    assert r.status_code == 200 and r.content == JPEG
    assert r.headers["content-type"] == "image/jpeg"
    assert "immutable" in r.headers["cache-control"]
    assert client.get("/api/v1/config").status_code == 401  # API по-прежнему закрыт


def test_endpoint_errors_use_the_common_error_format(make_client, llm, catalog):
    client = make_client(llm, catalog)
    client.app.state.container.images = proxy(lambda r: httpx.Response(404))
    assert client.get("/images/w500/abcde.jpg").json()["error"]["code"] == "NOT_FOUND"
    assert client.get("/images/w9999/abcde.jpg").status_code == 404
    client.app.state.container.images = proxy(lambda r: httpx.Response(500))
    r = client.get("/images/w500/abcde.jpg")
    assert r.status_code == 502 and r.json()["error"]["code"] == "IMAGE_UPSTREAM_ERROR"


def test_tmdb_catalog_serves_posters_through_our_server_when_public_url_is_set():
    s = Settings(
        _env_file=None, llm_api_key="k", tmdb_api_key="t", public_base_url="http://1.2.3.4:8001/"
    )
    assert (
        build_catalog(s).image_url("/abc.jpg", "poster")
        == "http://1.2.3.4:8001/images/w500/abc.jpg"
    )
    direct = Settings(_env_file=None, llm_api_key="k", tmdb_api_key="t")
    assert (
        build_catalog(direct).image_url("/abc.jpg", "poster")
        == "https://image.tmdb.org/t/p/w500/abc.jpg"
    )
