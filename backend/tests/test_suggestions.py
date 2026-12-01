"""Подсказки к запросу: эндпоинт, разбор ответа модели, лимит и адаптеры (на подготовленных ответах)."""

import json

import httpx
import pytest

from app.domain.types import Operation
from app.llm.anthropic import AnthropicLlmProvider
from app.llm.base import LlmRateLimited, LlmTimeout, LlmUnavailable, SuggestRequest
from app.llm.demo import DemoLlmProvider
from app.llm.openai_compat import SUGGEST_TIMEOUT, OpenAiCompatibleLlmProvider
from app.services.suggestions import RateWindow, parse_suggestions
from tests.conftest import HEADERS, OTHER_HEADERS, llm_json


def sg(*items: str) -> str:
    return json.dumps({"suggestions": list(items)}, ensure_ascii=False)


def post(client, **body):
    return client.post("/api/v1/suggestions", json=body, headers=HEADERS)


# ------------------------------------------------------------------ разбор ответа
def test_parse_cleans_dedups_and_drops_the_query_itself():
    raw = sg(' "Доброе кино 80-х" ', "доброе   кино 80-х", "Только комедии", "", "Только комедии")
    assert parse_suggestions(raw, "только комедии", 5) == ["Доброе кино 80-х"]


def test_parse_accepts_markdown_fence_and_ignores_extra_fields():
    raw = '```json\n{"suggestions": ["A", "B"], "note": "x"}\n```'
    assert parse_suggestions(raw, "", 5) == ["A", "B"]


def test_parse_truncates_long_items_and_limits_count():
    out = parse_suggestions(sg("x" * 500, "b", "c"), "", 2)
    assert len(out) == 2 and len(out[0]) == 120


@pytest.mark.parametrize(
    "raw", ["нет json", "{}", '{"suggestions": "строка"}', '{"suggestions": [1']
)
def test_parse_rejects_garbage(raw):
    with pytest.raises(ValueError):
        parse_suggestions(raw, "", 5)


# ------------------------------------------------------------------ эндпоинт
def test_suggest_returns_list_and_passes_context(client, llm):
    llm.suggest_responses.append(sg("Только до 2000 года", "Без мрачных сюжетов", "Из Европы"))
    r = post(client, query="доброе кино", count=3)
    assert r.status_code == 200, r.text
    assert r.json() == {
        "suggestions": ["Только до 2000 года", "Без мрачных сюжетов", "Из Европы"],
        "is_demo": False,
    }
    req = llm.suggest_requests[0]
    assert (req.operation, req.query, req.count) == (Operation.CREATE, "доброе кино", 3)
    assert req.existing == () and req.collection_title is None


def test_suggest_with_empty_query_is_allowed(client, llm):
    llm.suggest_responses.append(sg("Идея 1", "Идея 2"))
    assert post(client, query="").status_code == 200
    assert llm.suggest_requests[0].query == ""


def test_suggest_for_collection_sends_its_title_and_titles(client, llm, api):
    llm.responses.append(llm_json([("Alpha", 1985), ("Beta", 1990)], title="Тёплая полка"))
    cid = api.create_collection("добрая", count=2)["id"]
    llm.suggest_responses.append(sg("только до 1990 года"))
    r = post(client, operation="refine", collection_id=cid, query="")
    assert r.status_code == 200, r.text
    req = llm.suggest_requests[0]
    assert req.operation == Operation.REFINE
    assert req.collection_title == "Тёплая полка"
    assert {t.title for t in req.existing} == {"Alpha", "Beta"}


def test_other_users_collection_is_not_visible(client, llm, api):
    llm.responses.append(llm_json([("Alpha", 1985)]))
    cid = api.create_collection("тихое кино", count=1)["id"]
    r = client.post(
        "/api/v1/suggestions",
        json={"operation": "append", "collection_id": cid},
        headers=OTHER_HEADERS,
    )
    assert r.status_code == 404
    assert llm.suggest_requests == []


def test_operation_without_collection_falls_back_to_create(client, llm):
    llm.suggest_responses.append(sg("A"))
    assert post(client, operation="refine", query="что-то").status_code == 200
    assert llm.suggest_requests[0].operation == Operation.CREATE


@pytest.mark.parametrize("body", [{"count": 0}, {"count": 7}, {"query": "я" * 501}, {"extra": 1}])
def test_validation(client, body):
    assert post(client, **body).status_code == 422


def test_requires_install_id(client):
    assert client.post("/api/v1/suggestions", json={}).status_code == 401


@pytest.mark.parametrize(
    ("error", "status", "code"),
    [
        (LlmTimeout("t"), 504, "LLM_TIMEOUT"),
        (LlmRateLimited(), 429, "LLM_RATE_LIMITED"),
        (LlmUnavailable("u"), 503, "LLM_UNAVAILABLE"),
    ],
)
def test_llm_failures_map_to_http_errors(client, llm, error, status, code):
    llm.suggest_responses.append(error)
    r = post(client, query="x")
    assert (r.status_code, r.json()["error"]["code"]) == (status, code)


@pytest.mark.parametrize("raw", ["не json", sg(), sg("доброе кино")])
def test_invalid_or_empty_answer_is_an_error(client, llm, raw):
    llm.suggest_responses.append(raw)
    r = post(client, query="доброе кино")  # единственная подсказка совпала с запросом
    assert r.status_code == 502
    assert r.json()["error"]["code"] == "LLM_INVALID_RESPONSE"


def test_rate_limit_per_user(make_client, llm, catalog):
    c = make_client(llm, catalog, suggestion_rate_limit_per_minute=2)
    llm.suggest_responses.extend([sg("A"), sg("B"), sg("C")])
    assert post(c, query="x").status_code == 200
    assert post(c, query="x").status_code == 200
    r = post(c, query="x")
    assert r.status_code == 429 and r.json()["error"]["code"] == "RATE_LIMITED"
    assert len(llm.suggest_requests) == 2  # третий вызов до модели не дошёл
    other = c.post("/api/v1/suggestions", json={"query": "x"}, headers=OTHER_HEADERS)
    assert other.status_code == 200  # лимит по пользователям раздельный


def test_rate_window_expires():
    now = [0.0]
    w = RateWindow(1, 60, clock=lambda: now[0])
    assert w.allow("u") and not w.allow("u")
    now[0] = 61
    assert w.allow("u")


# ------------------------------------------------------------------ демо и адаптеры
def test_demo_suggestions_are_valid_and_differ_from_query():
    demo = DemoLlmProvider()
    for op in (Operation.CREATE, Operation.APPEND, Operation.REFINE):
        for q in ("", "доброе кино"):
            out = parse_suggestions(demo.suggest(SuggestRequest(op, q, 5)), q, 5)
            assert 3 <= len(out) <= 5 and len(set(out)) == len(out)


def test_demo_endpoint_is_marked_demo(make_client, catalog):
    c = make_client(DemoLlmProvider(), catalog)
    body = post(c, query="доброе кино").json()
    assert body["is_demo"] is True and body["suggestions"]


def test_deepseek_suggest_request_shape_and_short_timeout():
    seen = {}

    def handler(request: httpx.Request) -> httpx.Response:
        seen["body"] = json.loads(request.content)
        seen["timeout"] = request.extensions["timeout"]
        return httpx.Response(200, json={"choices": [{"message": {"content": sg("A", "B")}}]})

    llm = OpenAiCompatibleLlmProvider(
        "deepseek",
        "https://api.deepseek.com",
        "sk-test-key-123456",
        "deepseek-chat",
        90,
        client=httpx.Client(transport=httpx.MockTransport(handler)),
    )
    text = llm.suggest(SuggestRequest(Operation.CREATE, "космос", 4))
    assert parse_suggestions(text, "", 5) == ["A", "B"]
    body = seen["body"]
    assert body["response_format"] == {"type": "json_object"}
    assert body["max_tokens"] <= 800
    user = json.loads(body["messages"][1]["content"])
    assert user == {"operation": "create", "query": "космос", "count": 4, "locale": "ru"}
    assert seen["timeout"]["read"] == SUGGEST_TIMEOUT
    assert "sk-test" not in body["messages"][0]["content"] + body["messages"][1]["content"]


def test_anthropic_suggest_request_shape():
    seen = {}

    def handler(request: httpx.Request) -> httpx.Response:
        seen["body"] = json.loads(request.content)
        return httpx.Response(200, json={"content": [{"type": "text", "text": sg("A")}]})

    llm = AnthropicLlmProvider(
        "key", "claude-test", 90, client=httpx.Client(transport=httpx.MockTransport(handler))
    )
    assert parse_suggestions(llm.suggest(SuggestRequest(Operation.REFINE, "x", 3)), "", 3) == ["A"]
    assert seen["body"]["max_tokens"] <= 800
    assert json.loads(seen["body"]["messages"][0]["content"])["operation"] == "refine"
