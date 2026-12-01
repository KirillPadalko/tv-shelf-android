import json
import os
import tempfile
from collections.abc import Callable, Iterator
from pathlib import Path

import pgserver
import pytest
from alembic.config import Config
from fastapi.testclient import TestClient
from sqlalchemy import create_engine, text
from sqlalchemy.orm import Session, sessionmaker

from alembic import command
from app.catalog.base import CatalogEntry
from app.config import Settings
from app.db import make_session_factory
from app.domain.types import MediaType
from app.llm.base import LlmProvider, LlmRequest, SuggestRequest
from app.main import build_container, create_app

BACKEND_DIR = Path(__file__).resolve().parent.parent
HEADERS = {"X-Install-Id": "test-install-0001"}
OTHER_HEADERS = {"X-Install-Id": "test-install-0002"}


# ------------------------------------------------------------------ database
@pytest.fixture(scope="session")
def database_url() -> Iterator[str]:
    """Настоящий PostgreSQL: временный кластер pgserver, схема создаётся миграциями Alembic."""
    with tempfile.TemporaryDirectory() as tmp:
        server = pgserver.get_server(Path(tmp) / "pg")
        server.psql("create database shelf_test;")
        socket_dir = server.get_uri().split("host=")[-1]
        url = f"postgresql+psycopg:///shelf_test?host={socket_dir}&user=postgres"
        os.environ["DATABASE_URL"] = url
        cfg = Config(str(BACKEND_DIR / "alembic.ini"))
        cfg.set_main_option("script_location", str(BACKEND_DIR / "alembic"))
        command.upgrade(cfg, "head")
        yield url
        server.cleanup()


@pytest.fixture(scope="session")
def session_factory(database_url: str) -> sessionmaker[Session]:
    return make_session_factory(create_engine(database_url))


@pytest.fixture(autouse=True)
def _clean_db(session_factory: sessionmaker[Session]) -> Iterator[None]:
    yield
    with session_factory() as s:
        s.execute(
            text(
                "truncate table watch_status_events, collection_revisions, generation_jobs, "
                "collection_items, ratings, media_items, collections, users cascade"
            )
        )
        s.commit()


# --------------------------------------------------------------------- fakes
class FakeCatalog:
    """Каталог на словаре. Название нормализуется только регистром."""

    name = "demo"  # источник совпадает с name провайдера, чтобы строились URL
    is_demo = True

    def __init__(self, entries: list[CatalogEntry] | None = None) -> None:
        self.entries = {e.source_id: e for e in (entries or [])}
        self.fail_with: Exception | None = None
        self.search_calls = 0

    def search(self, title: str, year: int | None, media_type: MediaType) -> list[CatalogEntry]:
        self.search_calls += 1
        if self.fail_with:
            raise self.fail_with
        return [e for e in self.entries.values() if e.title.lower() == title.lower()]

    def details(self, source_id: str, media_type: MediaType) -> CatalogEntry:
        if self.fail_with:
            raise self.fail_with
        return self.entries[source_id]

    def image_url(self, path: str | None, kind: str) -> str | None:
        return f"https://img.test/{kind}{path}" if path else None


class ScriptedLlm:
    """LLM, возвращающая заранее заданные ответы по очереди; запоминает запросы."""

    name = "scripted"
    is_demo = False

    def __init__(self, responses: list[str | Exception] | None = None) -> None:
        self.responses = list(responses or [])
        self.requests: list[LlmRequest] = []
        self.suggest_responses: list[str | Exception] = []
        self.suggest_requests: list[SuggestRequest] = []

    def suggest(self, request: SuggestRequest) -> str:
        self.suggest_requests.append(request)
        if not self.suggest_responses:
            raise AssertionError("ScriptedLlm: нет подготовленного ответа для suggest")
        nxt = self.suggest_responses.pop(0)
        if isinstance(nxt, Exception):
            raise nxt
        return nxt

    def generate(self, request: LlmRequest) -> str:
        self.requests.append(request)
        if not self.responses:
            raise AssertionError("ScriptedLlm: нет подготовленного ответа")
        nxt = self.responses.pop(0)
        if isinstance(nxt, Exception):
            raise nxt
        return nxt


def entry(title: str, year: int, media_type: MediaType = MediaType.MOVIE, **kw) -> CatalogEntry:
    slug = title.lower().replace(" ", "-")
    return CatalogEntry(
        source="demo",
        source_id=f"{slug}-{year}",
        media_type=media_type,
        title=title,
        original_title=None,
        release_year=year,
        poster_path=kw.pop("poster_path", f"/{slug}.jpg"),
        genres=kw.pop("genres", ("Drama",)),
        **kw,
    )


def llm_json(
    items: list[tuple[str, int]],
    title: str = "Тестовая подборка",
    removals: list[tuple[str, int, str]] | None = None,
    media_type: str = "movie",
    criteria: dict | None = None,
    status: str = "success",
) -> str:
    """Ответ LLM в формате DeepSeek Recommendation Engine."""
    return json.dumps(
        {
            "collection": {"title": title, "description": "Описание", "mood": "тёплое"},
            "recommendations": [
                {
                    "title": t,
                    "original_title": None,
                    "release_year": y,
                    "media_type": media_type,
                    "relevance_score": 95 - i,
                    "reason": f"Подходит: {t}",
                    "match_tags": ["тег"],
                }
                for i, (t, y) in enumerate(items)
            ],
            "interpreted_criteria": criteria or {"media_types": [media_type]},
            "removals": [{"title": t, "year": y, "reason": r} for t, y, r in (removals or [])],
            "result_status": status,
        },
        ensure_ascii=False,
    )


CATALOG_ENTRIES = [
    entry("Alpha", 1985),
    entry("Beta", 1990),
    entry("Gamma", 1995),
    entry("Delta", 1999),
    entry("Epsilon", 2005),
    entry("Zeta", 2010),
]


@pytest.fixture
def catalog() -> FakeCatalog:
    return FakeCatalog(CATALOG_ENTRIES)


@pytest.fixture
def llm() -> ScriptedLlm:
    return ScriptedLlm()


@pytest.fixture
def make_client(
    session_factory: sessionmaker[Session],
) -> Callable[..., TestClient]:
    def _make(llm: LlmProvider, catalog: FakeCatalog, **settings_kw) -> TestClient:
        settings = Settings(_env_file=None, **settings_kw)
        container = build_container(
            settings, session_factory, catalog=catalog, llm=llm, run_jobs_inline=True
        )
        container.jobs._pipeline._sleep = lambda _s: None  # без реальных пауз в ретраях
        return TestClient(create_app(container))

    return _make


@pytest.fixture
def client(llm: ScriptedLlm, catalog: FakeCatalog, make_client) -> TestClient:
    return make_client(llm, catalog)


# ------------------------------------------------------------------- helpers
class Api:
    """Небольшая обёртка над TestClient для читаемых тестов."""

    def __init__(self, client: TestClient, headers: dict = HEADERS) -> None:
        self.c = client
        self.h = headers

    def generate(self, **body) -> dict:
        r = self.c.post("/api/v1/generations", json=body, headers=self.h)
        assert r.status_code in (200, 202), r.text
        return r.json()

    def job(self, job_id: str) -> dict:
        return self.c.get(f"/api/v1/generations/{job_id}", headers=self.h).json()

    def apply(self, job_id: str, **body) -> dict:
        r = self.c.post(f"/api/v1/generations/{job_id}/apply", json=body, headers=self.h)
        assert r.status_code == 200, r.text
        return r.json()

    def create_collection(self, prompt: str = "тест", **kw) -> dict:
        job = self.generate(operation="create", prompt=prompt, **kw)
        job = self.job(job["id"])
        assert job["status"] == "READY", job
        return self.apply(job["id"])

    def collection(self, cid: str, **params) -> dict:
        r = self.c.get(f"/api/v1/collections/{cid}", headers=self.h, params=params)
        assert r.status_code == 200, r.text
        return r.json()

    def patch_item(self, cid: str, iid: str, **body) -> dict:
        r = self.c.patch(f"/api/v1/collections/{cid}/items/{iid}", json=body, headers=self.h)
        assert r.status_code == 200, r.text
        return r.json()


@pytest.fixture
def api(client: TestClient) -> Api:
    return Api(client)
