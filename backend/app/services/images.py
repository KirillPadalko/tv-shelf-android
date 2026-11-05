"""Кэширующий прокси картинок TMDB.

Зачем: `image.tmdb.org` бывает недоступен из сети пользователя (блокировки), а сервер до него
достаёт. Приложение берёт постеры у backend, backend — у TMDB. Разрешены только картинки TMDB
по белому списку размеров и имён: это не открытый прокси.
"""

import re
import threading
from collections import OrderedDict
from dataclasses import dataclass

import httpx

ALLOWED_SIZES = {"w92", "w154", "w185", "w342", "w500", "w780", "w1280", "original"}
NAME_RE = re.compile(r"^[A-Za-z0-9_-]{5,64}\.(jpg|jpeg|png|webp)$")
MAX_IMAGE_BYTES = 8 * 1024 * 1024


class ImageNotFound(Exception):
    pass


class ImageUnavailable(Exception):
    pass


@dataclass(frozen=True)
class Image:
    content: bytes
    content_type: str


class ImageProxy:
    def __init__(
        self,
        upstream_base: str,
        client: httpx.Client | None = None,
        cache_bytes: int = 64 * 1024 * 1024,
    ) -> None:
        self._base = upstream_base.rstrip("/") + "/"
        self._client = client or httpx.Client(timeout=10, follow_redirects=False)
        self._cache: OrderedDict[str, Image] = OrderedDict()
        self._cache_size = 0
        self._cache_limit = cache_bytes
        self._lock = threading.Lock()

    @staticmethod
    def is_valid(size: str, name: str) -> bool:
        return size in ALLOWED_SIZES and bool(NAME_RE.match(name))

    def get(self, size: str, name: str) -> Image:
        if not self.is_valid(size, name):
            raise ImageNotFound(f"{size}/{name}")
        key = f"{size}/{name}"
        with self._lock:
            hit = self._cache.get(key)
            if hit is not None:
                self._cache.move_to_end(key)
                return hit
        try:
            resp = self._client.get(self._base + key)
        except httpx.HTTPError as exc:
            raise ImageUnavailable(type(exc).__name__) from exc
        if resp.status_code == 404:
            raise ImageNotFound(key)
        content_type = resp.headers.get("content-type", "")
        if resp.status_code != 200 or not content_type.startswith("image/"):
            raise ImageUnavailable(f"HTTP {resp.status_code}")
        if len(resp.content) > MAX_IMAGE_BYTES:
            raise ImageUnavailable("image too large")
        image = Image(resp.content, content_type)
        with self._lock:
            self._cache[key] = image
            self._cache_size += len(image.content)
            while self._cache_size > self._cache_limit and self._cache:
                _, old = self._cache.popitem(last=False)
                self._cache_size -= len(old.content)
        return image
