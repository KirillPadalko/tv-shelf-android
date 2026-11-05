"""Сценарии генерации: append/refine/rebuild, ручные правки, ревизии, ошибки провайдеров."""

import json

import pytest

from app.catalog.base import CatalogEntry, CatalogUnavailable
from app.config import Settings
from app.domain.types import MediaType
from app.llm.base import LlmRateLimited, LlmTimeout, LlmUnavailable
from app.main import build_llm
from tests.conftest import HEADERS, Api, FakeCatalog, ScriptedLlm, llm_json


@pytest.fixture
def abc(api: Api, llm: ScriptedLlm) -> dict:
    llm.responses = [llm_json([("Alpha", 1985), ("Beta", 1990), ("Gamma", 1995)])]
    return api.create_collection("исходный запрос", count=3)


def run(api: Api, **body) -> dict:
    return api.job(api.generate(**body)["id"])


def titles(collection: dict) -> list[str]:
    return [i["media"]["title"] for i in collection["items"]]


def item(collection: dict, title: str) -> dict:
    return next(i for i in collection["items"] if i["media"]["title"] == title)


# ------------------------------------------------------------------- create
def test_create_generates_preview_without_touching_collections(api: Api, llm):
    llm.responses = [llm_json([("Alpha", 1985), ("Beta", 1990)])]
    job = run(api, operation="create", prompt="что-нибудь", count=2)
    assert job["status"] == "READY"
    assert [a["entry"]["title"] for a in job["preview"]["added"]] == ["Alpha", "Beta"]
    assert job["preview"]["is_demo"] is True
    assert api.c.get("/api/v1/collections", headers=HEADERS).json()["items"] == []  # не принято


def test_user_can_drop_items_from_preview_before_accepting(api: Api, llm):
    llm.responses = [llm_json([("Alpha", 1985), ("Beta", 1990), ("Gamma", 1995)])]
    job = run(api, operation="create", prompt="что-нибудь", count=3)
    drop = job["preview"]["added"][1]["key"]
    col = api.apply(job["id"], exclude_added=[drop])
    assert titles(col) == ["Alpha", "Gamma"]


def test_apply_twice_and_cancelled_jobs_are_rejected(api: Api, llm):
    llm.responses = [llm_json([("Alpha", 1985)])]
    job = run(api, operation="create", prompt="что-нибудь", count=1)
    api.apply(job["id"])
    again = api.c.post(f"/api/v1/generations/{job['id']}/apply", json={}, headers=HEADERS)
    assert again.status_code == 409 and again.json()["error"]["code"] == "JOB_NOT_READY"

    llm.responses = [llm_json([("Beta", 1990)])]
    job2 = run(api, operation="create", prompt="ещё", count=1)
    assert (
        api.c.post(f"/api/v1/generations/{job2['id']}/cancel", headers=HEADERS).status_code == 200
    )
    r = api.c.post(f"/api/v1/generations/{job2['id']}/apply", json={}, headers=HEADERS)
    assert r.status_code == 409


def test_emptied_preview_cannot_create_empty_collection(api: Api, llm):
    llm.responses = [llm_json([("Alpha", 1985)])]
    job = run(api, operation="create", prompt="что-нибудь", count=1)
    r = api.c.post(
        f"/api/v1/generations/{job['id']}/apply",
        json={"exclude_added": [job["preview"]["added"][0]["key"]]},
        headers=HEADERS,
    )
    assert r.status_code == 422 and r.json()["error"]["code"] == "NOTHING_TO_APPLY"


# ------------------------------------------------------------------- append
def test_append_adds_new_without_changing_existing(api: Api, abc: dict, llm: ScriptedLlm):
    pinned = item(abc, "Alpha")
    api.patch_item(abc["id"], pinned["id"], is_pinned=True)
    api.patch_item(abc["id"], item(abc, "Beta")["id"], watch_status="WATCHED")
    llm.responses = [llm_json([("Alpha", 1985), ("Delta", 1999), ("Epsilon", 2005)])]
    job = run(api, operation="append", collection_id=abc["id"], count=2)
    assert [a["entry"]["title"] for a in job["preview"]["added"]] == ["Delta", "Epsilon"]
    assert job["preview"]["removed"] == []
    col = api.apply(job["id"])
    assert titles(col) == ["Alpha", "Beta", "Gamma", "Delta", "Epsilon"]
    assert item(col, "Alpha")["is_pinned"] is True
    assert item(col, "Beta")["watch_status"] == "WATCHED"
    # LLM получила список существующих, чтобы не повторять их
    assert {t.title for t in llm.requests[-1].existing} >= {"Alpha", "Beta", "Gamma"}


# ------------------------------------------------------------------- refine
def test_refine_never_removes_pinned_and_removal_needs_confirmation(
    api: Api, abc: dict, llm: ScriptedLlm
):
    api.patch_item(abc["id"], item(abc, "Alpha")["id"], is_pinned=True)
    llm.responses = [
        llm_json(
            [("Delta", 1999)],
            removals=[("Alpha", 1985, "слишком мрачно"), ("Gamma", 1995, "слишком мрачно")],
        )
    ]
    job = run(api, operation="refine", collection_id=abc["id"], prompt="убери мрачное", count=1)
    proposed = [r["title"] for r in job["preview"]["removed"]]
    assert proposed == ["Gamma"]  # закреплённый Alpha не предлагается

    # Без подтверждения существующие остаются.
    col = api.apply(job["id"])
    assert titles(col) == ["Alpha", "Beta", "Gamma", "Delta"]
    assert "убери мрачное" in col["current_prompt"]


def test_refine_with_accepted_removal(api: Api, abc: dict, llm: ScriptedLlm):
    llm.responses = [llm_json([("Delta", 1999)], removals=[("Gamma", 1995, "не подходит")])]
    job = run(api, operation="refine", collection_id=abc["id"], prompt="уточнение", count=1)
    gamma_id = job["preview"]["removed"][0]["item_id"]
    col = api.apply(job["id"], accepted_removals=[gamma_id])
    assert titles(col) == ["Alpha", "Beta", "Delta"]


def test_cannot_apply_removal_that_was_not_proposed(api: Api, abc: dict, llm: ScriptedLlm):
    llm.responses = [llm_json([("Delta", 1999)])]
    job = run(api, operation="refine", collection_id=abc["id"], prompt="уточнение", count=1)
    r = api.c.post(
        f"/api/v1/generations/{job['id']}/apply",
        json={"accepted_removals": [item(abc, "Alpha")["id"]]},
        headers=HEADERS,
    )
    assert r.status_code == 422 and r.json()["error"]["code"] == "REMOVAL_NOT_PROPOSED"


def test_refine_year_limit_filters_new_and_proposes_old(api: Api, llm: ScriptedLlm):
    llm.responses = [llm_json([("Alpha", 1985), ("Epsilon", 2005)])]
    col = api.create_collection("кино", count=2)
    llm.responses = [llm_json([("Zeta", 2010), ("Delta", 1999)])]
    job = run(
        api,
        operation="refine",
        collection_id=col["id"],
        prompt="только до 2000",
        year_to=1999,
        count=1,
    )
    assert [a["entry"]["title"] for a in job["preview"]["added"]] == ["Delta"]
    assert {"title": "Zeta", "year": 2010, "reason": "year_out_of_range"} in job["preview"][
        "rejected"
    ]
    assert [r["title"] for r in job["preview"]["removed"]] == ["Epsilon"]


def test_stale_job_is_rejected_after_collection_changed(api: Api, abc: dict, llm: ScriptedLlm):
    llm.responses = [llm_json([("Delta", 1999)])]
    job = run(api, operation="append", collection_id=abc["id"], count=1)
    api.patch_item(abc["id"], item(abc, "Beta")["id"], is_pinned=True)  # меняет состав
    r = api.c.post(f"/api/v1/generations/{job['id']}/apply", json={}, headers=HEADERS)
    assert r.status_code == 409 and r.json()["error"]["code"] == "VERSION_CONFLICT"


def test_watch_status_change_does_not_make_job_stale(api: Api, abc: dict, llm: ScriptedLlm):
    llm.responses = [llm_json([("Delta", 1999)])]
    job = run(api, operation="append", collection_id=abc["id"], count=1)
    api.patch_item(abc["id"], item(abc, "Beta")["id"], watch_status="WATCHED")
    assert "Delta" in titles(api.apply(job["id"]))


# ------------------------------------------------------------------ rebuild
def test_rebuild_keeps_manual_exclusions_pins_and_statuses(api: Api, abc: dict, llm: ScriptedLlm):
    api.c.delete(
        f"/api/v1/collections/{abc['id']}/items/{item(abc, 'Beta')['id']}", headers=HEADERS
    )
    api.patch_item(abc["id"], item(abc, "Alpha")["id"], watch_status="WATCHED")
    # Новая версия на 3 места: Alpha (сохраняется), Delta и Epsilon (новые). Beta исключена.
    llm.responses = [
        llm_json([("Beta", 1990), ("Alpha", 1985), ("Delta", 1999), ("Epsilon", 2005)])
    ]
    job = run(api, operation="rebuild", collection_id=abc["id"], count=3)

    # LLM не получает текущие элементы, но знает исключённые, чтобы не предлагать их.
    sent = llm.requests[-1]
    assert sent.existing == () and [t.title for t in sent.excluded] == ["Beta"]
    preview = job["preview"]
    assert [a["entry"]["title"] for a in preview["added"]] == ["Delta", "Epsilon"]
    assert [r["title"] for r in preview["removed"]] == ["Gamma"]  # нет в новой версии

    # Применение без подтверждения ничего не удаляет.
    col = api.apply(job["id"])
    assert titles(col) == ["Alpha", "Gamma", "Delta", "Epsilon"]
    assert item(col, "Alpha")["watch_status"] == "WATCHED"
    with_excluded = api.collection(abc["id"], include_excluded="true")
    assert item(with_excluded, "Beta")["is_excluded"] is True  # исключение сохранилось


def test_rebuild_removal_is_confirmed_explicitly_and_can_be_undone(
    api: Api, abc: dict, llm: ScriptedLlm
):
    llm.responses = [llm_json([("Alpha", 1985), ("Beta", 1990), ("Delta", 1999)])]
    job = run(api, operation="rebuild", collection_id=abc["id"], count=3)
    gamma = job["preview"]["removed"][0]
    col = api.apply(job["id"], accepted_removals=[gamma["item_id"]])
    assert titles(col) == ["Alpha", "Beta", "Delta"]

    revisions = api.c.get(f"/api/v1/collections/{abc['id']}/revisions", headers=HEADERS).json()
    before = next(r for r in revisions if r["changes"].get("before_operation") == "rebuild")
    restored = api.c.post(
        f"/api/v1/collections/{abc['id']}/revisions/{before['id']}/restore", headers=HEADERS
    ).json()
    assert titles(restored) == ["Alpha", "Beta", "Gamma"]


def test_rebuild_never_removes_pinned_items(api: Api, abc: dict, llm: ScriptedLlm):
    api.patch_item(abc["id"], item(abc, "Gamma")["id"], is_pinned=True)
    llm.responses = [llm_json([("Alpha", 1985), ("Delta", 1999)])]
    job = run(api, operation="rebuild", collection_id=abc["id"], count=2)
    assert "Gamma" not in [r["title"] for r in job["preview"]["removed"]]


# ---------------------------------------------------------------- revisions
def test_restore_preserves_watch_progress_and_is_itself_undoable(
    api: Api, abc: dict, llm: ScriptedLlm
):
    llm.responses = [llm_json([("Delta", 1999)])]
    job = run(api, operation="append", collection_id=abc["id"], count=1)
    api.apply(job["id"])
    api.patch_item(abc["id"], item(abc, "Alpha")["id"], watch_status="WATCHED")

    revisions = api.c.get(f"/api/v1/collections/{abc['id']}/revisions", headers=HEADERS).json()
    ops = [r["operation"] for r in revisions]
    assert ops[0] == "APPEND" and "CREATE" in ops
    before = next(r for r in revisions if r["changes"].get("before_operation") == "append")
    restored = api.c.post(
        f"/api/v1/collections/{abc['id']}/revisions/{before['id']}/restore", headers=HEADERS
    ).json()
    assert titles(restored) == ["Alpha", "Beta", "Gamma"]  # Delta убрана
    assert item(restored, "Alpha")["watch_status"] == "WATCHED"  # прогресс не откатился

    after = api.c.get(f"/api/v1/collections/{abc['id']}/revisions", headers=HEADERS).json()
    assert after[0]["operation"] == "RESTORE"
    undo = next(r for r in after if r["prompt"] == "Состояние до восстановления")
    again = api.c.post(
        f"/api/v1/collections/{abc['id']}/revisions/{undo['id']}/restore", headers=HEADERS
    ).json()
    assert "Delta" in titles(again)


def test_restore_unknown_revision_is_404(api: Api, abc: dict):
    r = api.c.post(
        f"/api/v1/collections/{abc['id']}/revisions/00000000-0000-0000-0000-000000000000/restore",
        headers=HEADERS,
    )
    assert r.status_code == 404


# --------------------------------------------------------- catalog validation
def test_unconfirmed_and_mismatching_titles_are_rejected_and_replaced(api: Api, llm: ScriptedLlm):
    llm.responses = [
        llm_json([("Alpha", 1985), ("Выдуманный фильм", 1991), ("Beta", 1950)]),
        llm_json([("Gamma", 1995)]),
    ]
    job = run(api, operation="create", prompt="что-нибудь", count=2)
    assert job["status"] == "READY"
    assert [a["entry"]["title"] for a in job["preview"]["added"]] == ["Alpha", "Gamma"]
    reasons = {r["title"]: r["reason"] for r in job["preview"]["rejected"]}
    assert reasons == {"Выдуманный фильм": "not_found", "Beta": "year_mismatch"}
    # на добор LLM сообщили, что не подтвердилось
    assert set(llm.requests[1].avoid) == {"Выдуманный фильм", "Beta"}


def test_nothing_confirmed_fails_with_clear_code_and_bounded_llm_calls(api: Api, llm: ScriptedLlm):
    llm.responses = [llm_json([("Нет такого", 1991)])] * 10
    job = run(api, operation="create", prompt="что-нибудь", count=3)
    assert job["status"] == "FAILED" and job["error_code"] == "NO_VERIFIED_RESULTS"
    assert len(llm.requests) <= 4  # LLM_MAX_CALLS по умолчанию; повтор одного и того же не нужен


def test_partial_result_reports_shortfall_warning(api: Api, llm: ScriptedLlm):
    llm.responses = [llm_json([("Alpha", 1985), ("Нет такого", 1991)])] * 3
    job = run(api, operation="create", prompt="что-нибудь", count=3)
    assert job["status"] == "READY"
    assert [a["entry"]["title"] for a in job["preview"]["added"]] == ["Alpha"]
    assert "1 из 3" in job["preview"]["warnings"][0]


def test_catalog_outage_fails_job_with_code_and_nothing_is_saved(
    api: Api, llm: ScriptedLlm, catalog: FakeCatalog
):
    catalog.fail_with = CatalogUnavailable("down")
    llm.responses = [llm_json([("Alpha", 1985)])]
    job = run(api, operation="create", prompt="что-нибудь", count=1)
    assert job["status"] == "FAILED" and job["error_code"] == "CATALOG_UNAVAILABLE"
    assert api.c.get("/api/v1/collections", headers=HEADERS).json()["items"] == []
    r = api.c.post(f"/api/v1/generations/{job['id']}/apply", json={}, headers=HEADERS)
    assert r.status_code == 409


def test_type_filter_uses_catalog_data_not_llm_claim(api: Api, llm: ScriptedLlm, catalog):
    catalog.entries["show-2000"] = CatalogEntry(
        source="demo",
        source_id="show-2000",
        media_type=MediaType.TV,
        title="Show",
        original_title=None,
        release_year=2000,
    )
    # LLM честно называет Show сериалом, но пользователь просил только фильмы.
    llm.responses = [
        llm_json([("Show", 2000)], media_type="tv"),
        llm_json([("Alpha", 1985)], media_type="movie"),
    ]
    job = run(api, operation="create", prompt="только фильмы", media_types=["movie"], count=1)
    assert [a["entry"]["title"] for a in job["preview"]["added"]] == ["Alpha"]
    assert job["preview"]["rejected"][0]["reason"] == "type_not_requested"


# ----------------------------------------------------------- LLM error paths
def test_invalid_json_is_retried_once_with_validation_error(api: Api, llm: ScriptedLlm):
    llm.responses = ["это не JSON", llm_json([("Alpha", 1985)])]
    job = run(api, operation="create", prompt="что-нибудь", count=1)
    assert job["status"] == "READY"
    assert llm.requests[0].validation_error is None
    assert "JSON" in llm.requests[1].validation_error


def test_incomplete_and_extra_fields_fail_after_one_retry(api: Api, llm: ScriptedLlm):
    broken = json.loads(llm_json([("Alpha", 1985)]))
    del broken["recommendations"][0]["reason"]
    broken["recommendations"][0]["rating"] = 9.9
    llm.responses = [json.dumps(broken), json.dumps(broken), llm_json([("Alpha", 1985)])]
    job = run(api, operation="create", prompt="что-нибудь", count=1)
    assert job["status"] == "FAILED" and job["error_code"] == "LLM_INVALID_RESPONSE"
    assert len(llm.requests) == 2  # не бесконечно


def test_timeout_fails_and_a_new_request_succeeds(api: Api, llm: ScriptedLlm):
    llm.responses = [LlmTimeout("slow")]
    failed = run(api, operation="create", prompt="что-нибудь", count=1)
    assert failed["status"] == "FAILED" and failed["error_code"] == "LLM_TIMEOUT"
    llm.responses = [llm_json([("Alpha", 1985)])]
    ok = run(api, operation="create", prompt="что-нибудь", count=1)
    assert ok["status"] == "READY" and ok["id"] != failed["id"]


def test_rate_limit_is_retried_once(api: Api, llm: ScriptedLlm):
    llm.responses = [LlmRateLimited(retry_after=1), llm_json([("Alpha", 1985)])]
    assert run(api, operation="create", prompt="что-нибудь", count=1)["status"] == "READY"
    llm.responses = [LlmRateLimited(), LlmRateLimited()]
    job = run(api, operation="create", prompt="другой запрос", count=1)
    assert job["status"] == "FAILED" and job["error_code"] == "LLM_RATE_LIMITED"


def test_provider_outage_maps_to_error_code(api: Api, llm: ScriptedLlm):
    llm.responses = [LlmUnavailable("500"), LlmUnavailable("500")]
    job = run(api, operation="create", prompt="что-нибудь", count=1)
    assert job["status"] == "FAILED" and job["error_code"] == "LLM_UNAVAILABLE"


def test_idempotency_key_returns_same_job_without_new_llm_call(api: Api, llm: ScriptedLlm):
    llm.responses = [llm_json([("Alpha", 1985)])]
    body = {"operation": "create", "prompt": "что-нибудь", "count": 1}
    h = {**HEADERS, "Idempotency-Key": "retry-key-1"}
    first = api.c.post("/api/v1/generations", json=body, headers=h)
    second = api.c.post("/api/v1/generations", json=body, headers=h)
    assert first.status_code == 202 and second.status_code == 200
    assert first.json()["id"] == second.json()["id"]
    assert len(llm.requests) == 1


def test_generation_rate_limit(make_client, llm, catalog):
    client = make_client(llm, catalog, generation_rate_limit_per_minute=2)
    api = Api(client)
    for _ in range(2):
        llm.responses = [llm_json([("Alpha", 1985)])]
        api.generate(operation="create", prompt="что-нибудь", count=1)
    r = client.post(
        "/api/v1/generations",
        json={"operation": "create", "prompt": "ещё один", "count": 1},
        headers=HEADERS,
    )
    assert r.status_code == 429 and r.json()["error"]["code"] == "RATE_LIMITED"


@pytest.mark.parametrize(
    "body",
    [
        {"operation": "create", "prompt": ""},
        {"operation": "create", "prompt": "хочу кино", "collection_id": "x"},
        {"operation": "refine", "prompt": "x"},
        {"operation": "append"},
        {"operation": "bogus", "prompt": "хочу кино"},
        {"operation": "create", "prompt": "хочу кино", "count": 0},
        {"operation": "create", "prompt": "хочу кино", "year_from": 2000, "year_to": 1990},
        {"operation": "create", "prompt": "хочу кино", "unknown_field": 1},
    ],
)
def test_invalid_generation_requests_are_422(api: Api, body: dict):
    r = api.c.post("/api/v1/generations", json=body, headers=HEADERS)
    assert r.status_code == 422, r.text
    assert r.json()["error"]["code"] == "VALIDATION_ERROR"


def test_refine_requires_existing_collection(api: Api):
    r = api.c.post(
        "/api/v1/generations",
        json={
            "operation": "append",
            "collection_id": "00000000-0000-0000-0000-000000000000",
            "count": 1,
        },
        headers=HEADERS,
    )
    assert r.status_code == 404


# ------------------------------------------------------------ demo / no keys
def test_missing_api_keys_select_demo_providers():
    s = Settings(_env_file=None, llm_provider="deepseek", catalog_provider="tmdb")
    assert s.effective_llm_provider == "demo" and s.effective_catalog_provider == "demo"
    assert s.is_demo is True
    assert build_llm(s).is_demo is True
    configured = Settings(_env_file=None, llm_api_key="k", tmdb_api_key="t")
    assert configured.effective_llm_provider == "deepseek" and configured.is_demo is False


def test_full_demo_flow_marks_everything_as_demo_and_unverified(make_client_real_demo):
    api = Api(make_client_real_demo)
    col = api.create_collection("Недооценённые американские детективы 90-х", count=5)
    assert col["is_demo"] is True
    for it in col["items"]:
        media = it["media"]
        assert media["is_demo"] and not media["verified"] and media["source"] == "demo"
        assert media["poster_url"] is None and media["ratings"] == []
        assert 1990 <= media["release_year"] <= 1999
        assert "Демо" in it["relevance_reason"]


@pytest.fixture
def make_client_real_demo(session_factory):
    from fastapi.testclient import TestClient

    from app.main import build_container, create_app

    settings = Settings(_env_file=None)
    container = build_container(settings, session_factory, run_jobs_inline=True)
    return TestClient(create_app(container))


# ----------------------------------------------------- DeepSeek / режим без TMDB
def test_real_llm_without_tmdb_uses_unverified_catalog_and_is_flagged():
    s = Settings(_env_file=None, llm_api_key="k")
    assert s.effective_llm_provider == "deepseek"
    assert s.effective_catalog_provider == "unverified"
    assert s.is_demo is True  # непроверенные данные помечаются
    from app.main import build_catalog

    assert build_catalog(s).name == "llm"


def test_provider_selection_follows_configuration():
    assert (
        Settings(_env_file=None, llm_provider="anthropic", llm_api_key="k").effective_llm_provider
        == "anthropic"
    )
    assert (
        Settings(_env_file=None, llm_provider="demo", llm_api_key="k").effective_llm_provider
        == "demo"
    )
    assert build_llm(Settings(_env_file=None, llm_api_key="k")).name == "deepseek"


def test_unverified_catalog_accepts_llm_items_but_never_claims_verification(session_factory, llm):
    from fastapi.testclient import TestClient

    from app.catalog.unverified import UnverifiedCatalogProvider
    from app.main import build_container, create_app

    container = build_container(
        Settings(_env_file=None),
        session_factory,
        catalog=UnverifiedCatalogProvider(),
        llm=llm,
        run_jobs_inline=True,
    )
    api = Api(TestClient(create_app(container)))
    llm.responses = [llm_json([("Любой фильм", 1999), ("Другой фильм", 2004)])]
    col = api.create_collection("что-нибудь", count=2)
    assert col["is_demo"] is True and col["data_origin"] == "demo"
    for it in col["items"]:
        media = it["media"]
        assert media["verified"] is False and media["source"] == "llm"
        assert media["poster_url"] is None and media["ratings"] == []


def test_original_title_is_used_when_localized_title_is_not_found(api: Api, llm: ScriptedLlm):
    data = json.loads(llm_json([("Альфа по-русски", 1985)]))
    data["recommendations"][0]["original_title"] = "Alpha"
    llm.responses = [json.dumps(data)]
    job = run(api, operation="create", prompt="что-нибудь", count=1)
    assert [a["entry"]["title"] for a in job["preview"]["added"]] == ["Alpha"]


def test_unknown_year_still_verified_by_title(api: Api, llm: ScriptedLlm):
    data = json.loads(llm_json([("Alpha", 1985)]))
    data["recommendations"][0]["release_year"] = None
    llm.responses = [json.dumps(data)]
    assert run(api, operation="create", prompt="что-нибудь", count=1)["status"] == "READY"


def test_partial_status_adds_warning_and_insufficient_without_items_fails_clearly(
    api: Api, llm: ScriptedLlm
):
    llm.responses = [llm_json([("Alpha", 1985)], status="partial")]
    job = run(api, operation="create", prompt="узкий запрос", count=1)
    assert job["status"] == "READY"
    assert any("меньше подходящих" in w for w in job["preview"]["warnings"])

    empty = json.loads(llm_json([("Alpha", 1985)]))
    empty.update(recommendations=[], result_status="insufficient_candidates")
    llm.responses = [json.dumps(empty)]
    failed = run(api, operation="create", prompt="совсем узкий", count=3)
    assert failed["status"] == "FAILED" and failed["error_code"] == "NO_VERIFIED_RESULTS"


def test_access_token_protects_api_but_not_health(make_client, llm, catalog):
    client = make_client(llm, catalog, access_token="s3cret-token")
    assert client.get("/health").status_code == 200
    assert client.get("/api/v1/config").status_code == 401
    assert (
        client.get("/api/v1/collections", headers=HEADERS).json()["error"]["code"]
        == "ACCESS_TOKEN_REQUIRED"
    )
    bad = {**HEADERS, "X-Access-Token": "wrong"}
    assert client.get("/api/v1/collections", headers=bad).status_code == 401
    good = {**HEADERS, "X-Access-Token": "s3cret-token"}
    assert client.get("/api/v1/collections", headers=good).status_code == 200


def test_no_access_token_configured_means_open_api(client):
    assert client.get("/api/v1/config").status_code == 200
