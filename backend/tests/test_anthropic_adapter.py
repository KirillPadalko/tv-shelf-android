"""Адаптер LLM на подготовленных ответах. Живой API не вызывается."""

import json
import logging

import httpx
import pytest

from app.config import Settings
from app.domain.types import Operation
from app.llm.anthropic import AnthropicLlmProvider
from app.llm.base import LlmRateLimited, LlmRequest, LlmTimeout, LlmUnavailable
from app.llm.prompts import build_system_prompt, build_user_prompt
from app.logging_setup import RedactingFilter, redact

REQ = LlmRequest(Operation.CREATE, "доброе кино", 5)


def make(handler) -> AnthropicLlmProvider:
    return AnthropicLlmProvider(
        "sk-test-key-123456",
        "model-x",
        5,
        client=httpx.Client(transport=httpx.MockTransport(handler)),
    )


def test_request_shape_and_text_extraction():
    captured = {}

    def handler(request: httpx.Request) -> httpx.Response:
        import json

        captured["headers"], captured["body"] = request.headers, json.loads(request.content)
        return httpx.Response(200, json={"content": [{"type": "text", "text": '{"a": 1}'}]})

    assert make(handler).generate(REQ) == '{"a": 1}'
    assert captured["headers"]["x-api-key"] == "sk-test-key-123456"
    assert captured["body"]["model"] == "model-x"
    assert "доброе кино" in captured["body"]["messages"][0]["content"]


def test_error_mapping():
    with pytest.raises(LlmRateLimited) as rl:
        make(lambda r: httpx.Response(429, headers={"retry-after": "7"})).generate(REQ)
    assert rl.value.retry_after == 7
    with pytest.raises(LlmUnavailable):
        make(lambda r: httpx.Response(529)).generate(REQ)
    with pytest.raises(LlmUnavailable):
        make(lambda r: httpx.Response(400, text="secret echo")).generate(REQ)
    with pytest.raises(LlmUnavailable):
        make(lambda r: httpx.Response(200, json={"unexpected": True})).generate(REQ)

    def slow(request):
        raise httpx.ReadTimeout("slow")

    with pytest.raises(LlmTimeout):
        make(slow).generate(REQ)


def test_error_messages_do_not_leak_response_body_or_key():
    with pytest.raises(LlmUnavailable) as exc:
        make(lambda r: httpx.Response(400, text="echo sk-test-key-123456")).generate(REQ)
    assert "sk-test" not in str(exc.value)


def test_prompts_carry_constraints_and_exclusions_but_no_secret():
    from app.llm.base import KnownTitle

    req = LlmRequest(
        Operation.REFINE,
        "доброе кино",
        3,
        instruction="убери мрачное",
        year_to=1999,
        existing=(KnownTitle("Alpha", 1985, pinned=True),),
        excluded=(KnownTitle("Beta", 1990),),
        avoid=("Выдумка",),
    )
    text = build_user_prompt(req)
    payload = json.loads(text)
    assert payload["instruction"] == "убери мрачное"
    assert payload["year_to"] == 1999 and payload["locale"] == "ru"
    assert payload["existing_collection"]["items"] == [
        {"title": "Alpha", "year": 1985, "pinned": True}
    ]
    assert payload["pinned_titles"] == ["Alpha"]
    assert payload["excluded_titles"] == [{"title": "Beta", "year": 1990}]
    assert payload["avoid_titles"] == ["Выдумка"]
    system = build_system_prompt("ru")
    for needle in ("relevance_score", "release_year", "рейтинги", "removals", "JSON"):
        assert needle in system


def test_secrets_are_redacted_in_logs():
    assert "sk-abcdef123456" not in redact("key sk-abcdef123456 used")
    assert "abc.def.ghi-jkl" not in redact("Authorization: Bearer abc.def.ghi-jkl")
    assert "hunter22" not in redact("api_key=hunter22&x=1")
    record = logging.LogRecord("t", logging.INFO, "", 0, "token=%s", ("topsecret",), None)
    RedactingFilter().filter(record)
    assert "topsecret" not in record.msg


def test_secret_settings_are_not_in_repr():
    s = Settings(_env_file=None, llm_api_key="sk-live-xyz", tmdb_api_key="tm-live-xyz")
    assert "sk-live-xyz" not in repr(s) and "tm-live-xyz" not in repr(s)
