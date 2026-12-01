import httpx

from app.llm.base import (
    LlmRateLimited,
    LlmRequest,
    LlmTimeout,
    LlmUnavailable,
    SuggestRequest,
)
from app.llm.prompts import (
    SUGGEST_SYSTEM_PROMPT,
    build_suggest_prompt,
    build_system_prompt,
    build_user_prompt,
)

API_URL = "https://api.anthropic.com/v1/messages"
API_VERSION = "2023-06-01"
SUGGEST_TIMEOUT = 20.0


class AnthropicLlmProvider:
    """Адаптер Messages API. Ключ используется только в заголовке и нигде не логируется."""

    name = "anthropic"
    is_demo = False

    def __init__(
        self,
        api_key: str,
        model: str,
        timeout: float,
        client: httpx.Client | None = None,
    ) -> None:
        self._api_key = api_key
        self._model = model
        self._client = client or httpx.Client(timeout=timeout)

    def generate(self, request: LlmRequest) -> str:
        return self._message(
            build_system_prompt(request.language), build_user_prompt(request), 8000
        )

    def suggest(self, request: SuggestRequest) -> str:
        return self._message(
            SUGGEST_SYSTEM_PROMPT, build_suggest_prompt(request), 600, timeout=SUGGEST_TIMEOUT
        )

    def _message(
        self, system: str, user: str, max_tokens: int, timeout: float | None = None
    ) -> str:
        body = {
            "model": self._model,
            "max_tokens": max_tokens,
            "system": system,
            "messages": [{"role": "user", "content": user}],
        }
        headers = {
            "x-api-key": self._api_key,
            "anthropic-version": API_VERSION,
            "content-type": "application/json",
        }
        try:
            extra = {} if timeout is None else {"timeout": timeout}
            resp = self._client.post(API_URL, json=body, headers=headers, **extra)
        except httpx.TimeoutException as exc:
            raise LlmTimeout("LLM request timed out") from exc
        except httpx.HTTPError as exc:
            raise LlmUnavailable(f"LLM transport error: {type(exc).__name__}") from exc

        if resp.status_code == 429:
            retry_after = resp.headers.get("retry-after")
            raise LlmRateLimited(
                retry_after=float(retry_after) if retry_after and retry_after.isdigit() else None
            )
        if resp.status_code >= 500:
            raise LlmUnavailable(f"LLM provider error: HTTP {resp.status_code}")
        if resp.status_code >= 400:
            # Тело ответа не включаем в сообщение: оно может содержать данные запроса.
            raise LlmUnavailable(f"LLM request rejected: HTTP {resp.status_code}")

        try:
            blocks = resp.json()["content"]
            return "".join(b["text"] for b in blocks if b.get("type") == "text")
        except (KeyError, TypeError, ValueError) as exc:
            raise LlmUnavailable("LLM response had unexpected structure") from exc
