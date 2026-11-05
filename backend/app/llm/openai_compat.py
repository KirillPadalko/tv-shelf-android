"""Адаптер для OpenAI-совместимых Chat Completions API (в том числе DeepSeek)."""

import httpx

from app.llm.base import LlmRateLimited, LlmRequest, LlmTimeout, LlmUnavailable
from app.llm.prompts import build_system_prompt, build_user_prompt


class OpenAiCompatibleLlmProvider:
    """Ключ используется только в заголовке Authorization и нигде не логируется."""

    is_demo = False

    def __init__(
        self,
        name: str,
        base_url: str,
        api_key: str,
        model: str,
        timeout: float,
        client: httpx.Client | None = None,
        max_tokens: int = 6000,
    ) -> None:
        self.name = name
        self._url = base_url.rstrip("/") + "/chat/completions"
        self._api_key = api_key
        self._model = model
        self._max_tokens = max_tokens
        self._client = client or httpx.Client(timeout=timeout)

    def generate(self, request: LlmRequest) -> str:
        body = {
            "model": self._model,
            "messages": [
                {"role": "system", "content": build_system_prompt(request.language)},
                {"role": "user", "content": build_user_prompt(request)},
            ],
            "response_format": {"type": "json_object"},  # режим JSON (в промпте есть слово JSON)
            "temperature": 0.7,
            "max_tokens": self._max_tokens,
            "stream": False,
        }
        headers = {"Authorization": f"Bearer {self._api_key}", "Content-Type": "application/json"}
        try:
            resp = self._client.post(self._url, json=body, headers=headers)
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
            content = resp.json()["choices"][0]["message"]["content"]
        except (KeyError, IndexError, TypeError, ValueError) as exc:
            raise LlmUnavailable("LLM response had unexpected structure") from exc
        if not isinstance(content, str) or not content.strip():
            raise LlmUnavailable("LLM returned an empty message")
        return content
