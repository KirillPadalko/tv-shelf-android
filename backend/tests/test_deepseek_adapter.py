"""Адаптер DeepSeek (OpenAI-совместимый API) на подготовленных ответах. Живой API не вызывается."""

import json

import httpx
import pytest

from app.domain.types import Operation
from app.llm.base import LlmRateLimited, LlmRequest, LlmTimeout, LlmUnavailable
from app.llm.openai_compat import OpenAiCompatibleLlmProvider
from app.services.generation import parse_llm_result
from tests.conftest import llm_json

REQ = LlmRequest(Operation.CREATE, "добрая фантастика 80-х", 5)


def make(handler) -> OpenAiCompatibleLlmProvider:
    return OpenAiCompatibleLlmProvider(
        "deepseek",
        "https://api.deepseek.com/",
        "sk-test-key-123456",
        "deepseek-chat",
        5,
        client=httpx.Client(transport=httpx.MockTransport(handler)),
    )


def completion(text: str) -> httpx.Response:
    return httpx.Response(
        200, json={"choices": [{"message": {"role": "assistant", "content": text}}]}
    )


def test_request_shape_endpoint_auth_and_json_mode():
    seen = {}

    def handler(request: httpx.Request) -> httpx.Response:
        seen["url"] = str(request.url)
        seen["auth"] = request.headers["authorization"]
        seen["body"] = json.loads(request.content)
        return completion(llm_json([("Alpha", 1985)]))

    text = make(handler).generate(REQ)
    assert seen["url"] == "https://api.deepseek.com/chat/completions"
    assert seen["auth"] == "Bearer sk-test-key-123456"
    body = seen["body"]
    assert body["model"] == "deepseek-chat"
    assert body["response_format"] == {"type": "json_object"}
    assert [m["role"] for m in body["messages"]] == ["system", "user"]
    assert json.loads(body["messages"][1]["content"])["user_query"] == "добрая фантастика 80-х"
    assert parse_llm_result(text).items[0].title == "Alpha"  # ответ проходит контракт


def test_key_is_not_in_the_request_body_or_prompt():
    seen = {}

    def handler(request: httpx.Request) -> httpx.Response:
        seen["raw"] = request.content.decode()
        return completion("{}")

    make(handler).generate(REQ)
    assert "sk-test-key" not in seen["raw"]


def test_error_mapping():
    with pytest.raises(LlmRateLimited) as rl:
        make(lambda r: httpx.Response(429, headers={"retry-after": "4"})).generate(REQ)
    assert rl.value.retry_after == 4
    for status in (500, 503):
        with pytest.raises(LlmUnavailable):
            make(lambda r, s=status: httpx.Response(s)).generate(REQ)
    for status in (400, 401, 402):  # 402 — недостаточно средств на счёте
        with pytest.raises(LlmUnavailable) as exc:
            make(lambda r, s=status: httpx.Response(s, text="secret echo")).generate(REQ)
        assert "secret" not in str(exc.value)

    def slow(request):
        raise httpx.ReadTimeout("slow")

    with pytest.raises(LlmTimeout):
        make(slow).generate(REQ)


@pytest.mark.parametrize(
    "response",
    [
        httpx.Response(200, json={"unexpected": True}),
        httpx.Response(200, json={"choices": []}),
        httpx.Response(200, json={"choices": [{"message": {"content": "   "}}]}),
        httpx.Response(200, text="<html>proxy</html>"),
    ],
)
def test_malformed_provider_responses_are_unavailable_not_crashes(response):
    with pytest.raises(LlmUnavailable):
        make(lambda r: response).generate(REQ)
