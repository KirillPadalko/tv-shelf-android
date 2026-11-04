"""Коллекции через HTTP: создание, правки, статусы, дубли, порядок, изоляция пользователей."""

import pytest
from sqlalchemy import select
from sqlalchemy.exc import IntegrityError

from app.models.entities import CollectionItem, GenerationJob
from tests.conftest import HEADERS, OTHER_HEADERS, Api, llm_json


@pytest.fixture
def abc(api: Api, llm) -> dict:
    llm.responses = [llm_json([("Alpha", 1985), ("Beta", 1990), ("Gamma", 1995)], "Мои три")]
    return api.create_collection("три фильма", count=3)


def titles(collection: dict) -> list[str]:
    return [i["media"]["title"] for i in collection["items"]]


def test_create_collection_end_to_end(api: Api, abc: dict):
    assert abc["title"] == "Мои три"
    assert titles(abc) == ["Alpha", "Beta", "Gamma"]
    assert abc["item_count"] == 3 and abc["watched_count"] == 0
    assert abc["is_demo"] is True and abc["data_origin"] == "demo"
    first = abc["items"][0]
    assert first["added_by"] == "LLM"
    assert first["relevance_reason"] == "Подходит: Alpha"
    assert first["media"]["poster_url"] == "https://img.test/poster/alpha.jpg"
    assert first["media"]["ratings"] == []  # рейтингов не выдумываем
    listing = api.c.get("/api/v1/collections", headers=HEADERS).json()
    assert [c["id"] for c in listing["items"]] == [abc["id"]]
    assert listing["items"][0]["cover_posters"][0].endswith("/alpha.jpg")


def test_collections_persist_across_app_restart(abc: dict, llm, catalog, make_client):
    # «Перезапуск»: новый экземпляр приложения поверх той же БД.
    fresh = make_client(llm, catalog)
    r = fresh.get(f"/api/v1/collections/{abc['id']}", headers=HEADERS)
    assert r.status_code == 200 and titles(r.json()) == ["Alpha", "Beta", "Gamma"]


def test_get_and_patch_collection(api: Api, abc: dict):
    r = api.c.patch(
        f"/api/v1/collections/{abc['id']}",
        json={"title": "Новое имя", "description": "Новое описание"},
        headers=HEADERS,
    )
    assert r.status_code == 200
    body = r.json()
    assert (body["title"], body["description"]) == ("Новое имя", "Новое описание")
    assert api.collection(abc["id"])["title"] == "Новое имя"


def test_patch_rejects_stale_version_and_bad_data(api: Api, abc: dict):
    url = f"/api/v1/collections/{abc['id']}"
    stale = api.c.patch(url, json={"title": "X"}, headers={**HEADERS, "If-Match": "999"})
    assert stale.status_code == 409 and stale.json()["error"]["code"] == "VERSION_CONFLICT"
    for bad in ({"title": ""}, {"unknown": 1}, {"is_pinned": "maybe"}):
        r = api.c.patch(url, json=bad, headers=HEADERS)
        assert r.status_code == 422 and r.json()["error"]["code"] == "VALIDATION_ERROR"


def test_watch_status_changes_progress_and_is_recorded(api: Api, abc: dict, session_factory):
    a, b = abc["items"][0], abc["items"][1]
    api.patch_item(abc["id"], a["id"], watch_status="WATCHED")
    api.patch_item(abc["id"], b["id"], watch_status="WATCHLIST")
    col = api.collection(abc["id"])
    assert col["watched_count"] == 1 and col["item_count"] == 3
    watched_only = api.collection(abc["id"], status="WATCHED")
    assert titles(watched_only) == ["Alpha"]
    assert titles(api.collection(abc["id"], status="WATCHLIST")) == ["Beta"]
    # возврат в непросмотренные
    api.patch_item(abc["id"], a["id"], watch_status="UNWATCHED")
    assert api.collection(abc["id"])["watched_count"] == 0
    from app.models.entities import WatchStatusEvent

    with session_factory() as s:
        events = s.scalars(select(WatchStatusEvent)).all()
    assert len(events) == 3


def test_exclude_item_removes_it_from_active_list_and_progress(api: Api, abc: dict):
    a = abc["items"][0]
    api.patch_item(abc["id"], a["id"], watch_status="WATCHED")
    r = api.c.delete(f"/api/v1/collections/{abc['id']}/items/{a['id']}", headers=HEADERS)
    assert r.status_code == 204
    col = api.collection(abc["id"])
    assert titles(col) == ["Beta", "Gamma"]
    assert col["item_count"] == 2 and col["watched_count"] == 0  # знаменатель без исключённых
    with_excluded = api.collection(abc["id"], include_excluded="true")
    assert len(with_excluded["items"]) == 3


def test_excluded_item_can_be_restored_without_duplicate_row(api: Api, abc: dict, session_factory):
    a = abc["items"][0]
    api.c.delete(f"/api/v1/collections/{abc['id']}/items/{a['id']}", headers=HEADERS)
    r = api.c.post(
        f"/api/v1/collections/{abc['id']}/items",
        json={"media_item_id": a["media"]["id"]},
        headers=HEADERS,
    )
    assert r.status_code == 201 and r.json()["id"] == a["id"]
    assert api.collection(abc["id"])["item_count"] == 3
    with session_factory() as s:
        assert len(s.scalars(select(CollectionItem)).all()) == 3


def test_duplicates_are_rejected_by_api_and_database(api: Api, abc: dict, session_factory):
    a = abc["items"][0]
    r = api.c.post(
        f"/api/v1/collections/{abc['id']}/items",
        json={"media_item_id": a["media"]["id"]},
        headers=HEADERS,
    )
    assert r.status_code == 409 and r.json()["error"]["code"] == "DUPLICATE_ITEM"
    with session_factory() as s:
        existing = s.scalars(select(CollectionItem)).first()
        s.add(
            CollectionItem(
                collection_id=existing.collection_id, media_item_id=existing.media_item_id
            )
        )
        with pytest.raises(IntegrityError):
            s.commit()


def test_add_unknown_media_is_404(api: Api, abc: dict):
    r = api.c.post(
        f"/api/v1/collections/{abc['id']}/items",
        json={"media_item_id": "00000000-0000-0000-0000-000000000000"},
        headers=HEADERS,
    )
    assert r.status_code == 404


def test_pin_and_reorder_items(api: Api, abc: dict):
    ids = [i["id"] for i in abc["items"]]
    api.patch_item(abc["id"], ids[2], is_pinned=True)
    r = api.c.post(
        f"/api/v1/collections/{abc['id']}/items/reorder",
        json={"ids": [ids[2], ids[0], ids[1]]},
        headers=HEADERS,
    )
    assert r.status_code == 204
    col = api.collection(abc["id"])
    assert titles(col) == ["Gamma", "Alpha", "Beta"]
    assert col["items"][0]["is_pinned"] is True


def test_reorder_rejects_foreign_ids(api: Api, abc: dict):
    r = api.c.post(
        f"/api/v1/collections/{abc['id']}/items/reorder",
        json={"ids": ["00000000-0000-0000-0000-000000000000"]},
        headers=HEADERS,
    )
    assert r.status_code == 422 and r.json()["error"]["code"] == "UNKNOWN_IDS"


def test_collection_order_pinning_and_reordering(api: Api, llm):
    ids = []
    for n in range(3):
        llm.responses = [llm_json([("Alpha", 1985)], f"Коллекция {n}")]
        ids.append(api.create_collection(f"запрос {n}", count=1)["id"])
    order = lambda: [  # noqa: E731
        c["title"] for c in api.c.get("/api/v1/collections", headers=HEADERS).json()["items"]
    ]
    assert order() == ["Коллекция 2", "Коллекция 1", "Коллекция 0"]  # новые сверху
    r = api.c.post(
        "/api/v1/collections/reorder", json={"ids": [ids[0], ids[2], ids[1]]}, headers=HEADERS
    )
    assert r.status_code == 204
    assert order() == ["Коллекция 0", "Коллекция 2", "Коллекция 1"]
    api.c.patch(f"/api/v1/collections/{ids[1]}", json={"is_pinned": True}, headers=HEADERS)
    assert order()[0] == "Коллекция 1"


def test_pagination(api: Api, llm):
    for n in range(3):
        llm.responses = [llm_json([("Alpha", 1985)], f"К{n}")]
        api.create_collection(f"запрос {n}", count=1)
    first = api.c.get("/api/v1/collections?limit=2", headers=HEADERS).json()
    assert len(first["items"]) == 2 and first["next_cursor"]
    second = api.c.get(
        f"/api/v1/collections?limit=2&cursor={first['next_cursor']}", headers=HEADERS
    ).json()
    assert len(second["items"]) == 1 and second["next_cursor"] is None
    assert api.c.get("/api/v1/collections?cursor=%%%", headers=HEADERS).status_code == 422


def test_delete_collection(api: Api, abc: dict):
    assert api.c.delete(f"/api/v1/collections/{abc['id']}", headers=HEADERS).status_code == 204
    assert api.c.get(f"/api/v1/collections/{abc['id']}", headers=HEADERS).status_code == 404
    assert api.c.get("/api/v1/collections", headers=HEADERS).json()["items"] == []


def test_users_are_isolated(api: Api, abc: dict):
    other = Api(api.c, OTHER_HEADERS)
    assert other.c.get("/api/v1/collections", headers=OTHER_HEADERS).json()["items"] == []
    r = other.c.get(f"/api/v1/collections/{abc['id']}", headers=OTHER_HEADERS)
    assert r.status_code == 404
    r = other.c.patch(
        f"/api/v1/collections/{abc['id']}", json={"title": "взлом"}, headers=OTHER_HEADERS
    )
    assert r.status_code == 404


def test_media_details_endpoint(api: Api, abc: dict):
    media_id = abc["items"][0]["media"]["id"]
    r = api.c.get(f"/api/v1/media/{media_id}", headers=HEADERS)
    assert r.status_code == 200 and r.json()["title"] == "Alpha"
    assert api.c.get("/api/v1/media/not-a-uuid", headers=HEADERS).status_code == 422


def test_install_id_required_and_validated(client):
    assert client.get("/api/v1/collections").status_code == 401
    r = client.get("/api/v1/collections", headers={"X-Install-Id": "short"})
    assert r.status_code == 401 and r.json()["error"]["code"] == "INSTALL_ID_REQUIRED"


def test_health_and_config_are_public_and_report_demo(client):
    assert client.get("/health").json()["status"] == "ok"
    cfg = client.get("/api/v1/config").json()
    assert cfg["app_name"] == "Shelf" and cfg["is_demo"] is True


def test_active_job_blocks_second_generation_for_same_collection(
    api: Api, abc: dict, session_factory
):
    with session_factory() as s:
        from app.models.entities import User

        user = s.scalar(select(User).where(User.install_id == HEADERS["X-Install-Id"]))
        s.add(
            GenerationJob(
                user_id=user.id,
                collection_id=abc["id"],
                operation="append",
                prompt="",
                status="RUNNING",
                base_version=abc["version"],
            )
        )
        s.commit()
    r = api.c.post(
        "/api/v1/generations",
        json={"operation": "append", "collection_id": abc["id"], "count": 1},
        headers=HEADERS,
    )
    assert r.status_code == 409 and r.json()["error"]["code"] == "GENERATION_IN_PROGRESS"
