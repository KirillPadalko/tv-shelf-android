"""Подсказки к запросу: «как уточнить то, что вы ввели». Один короткий вызов LLM по кнопке."""

import json
import re
import threading
import time
from collections import defaultdict, deque
from uuid import UUID

from pydantic import ValidationError
from sqlalchemy.orm import Session

from app.domain.types import Operation
from app.errors import AppError
from app.llm.base import (
    KnownTitle,
    LlmError,
    LlmProvider,
    LlmRateLimited,
    LlmTimeout,
    SuggestRequest,
)
from app.models.entities import User
from app.schemas.llm_contract import SuggestionsResult
from app.services import collections as collection_service

CONTEXT_TITLES = 15  # сколько произведений коллекции показываем модели


class RateWindow:
    """Скользящее окно «не больше N вызовов в минуту» на ключ. Хранится в памяти процесса."""

    def __init__(self, limit: int, window_seconds: float = 60.0, clock=time.monotonic) -> None:
        self._limit = limit
        self._window = window_seconds
        self._clock = clock
        self._hits: dict[str, deque[float]] = defaultdict(deque)
        self._lock = threading.Lock()

    def allow(self, key: str) -> bool:
        now = self._clock()
        with self._lock:
            hits = self._hits[key]
            while hits and now - hits[0] >= self._window:
                hits.popleft()
            if len(hits) >= self._limit:
                return False
            hits.append(now)
            return True


def parse_suggestions(raw: str, query: str, count: int) -> list[str]:
    text = raw.strip()
    fence = re.search(r"```(?:json)?\s*(.*?)```", text, flags=re.S)
    if fence:
        text = fence.group(1).strip()
    start, end = text.find("{"), text.rfind("}")
    if start == -1 or end <= start:
        raise ValueError("no json object")
    try:
        result = SuggestionsResult.model_validate(json.loads(text[start : end + 1]))
    except (json.JSONDecodeError, ValidationError) as exc:
        raise ValueError("bad suggestions json") from exc
    same = query.strip().lower()
    return [s for s in result.suggestions if s.lower() != same][:count]


class SuggestionService:
    def __init__(self, llm: LlmProvider, rate_limit_per_minute: int, language: str = "ru") -> None:
        self._llm = llm
        self._rate = RateWindow(rate_limit_per_minute)
        self._language = language

    @property
    def is_demo(self) -> bool:
        return self._llm.is_demo

    def suggest(
        self,
        session: Session,
        user: User,
        *,
        operation: Operation,
        query: str,
        count: int,
        collection_id: UUID | None,
    ) -> list[str]:
        if not self._rate.allow(str(user.id)):
            raise AppError(429, "RATE_LIMITED", "Слишком много подсказок, подождите минуту")

        title: str | None = None
        existing: tuple[KnownTitle, ...] = ()
        if collection_id is not None:
            collection = collection_service.get_collection(session, user, collection_id)
            title = collection.title
            states = sorted(collection_service.item_states(collection), key=lambda s: s.sort_order)
            existing = tuple(
                KnownTitle(s.title, s.year, s.is_pinned) for s in states if not s.is_excluded
            )[:CONTEXT_TITLES]
        elif operation != Operation.CREATE:
            operation = Operation.CREATE  # без коллекции контекста нет: подсказываем новый запрос

        request = SuggestRequest(
            operation=operation,
            query=query,
            count=count,
            collection_title=title,
            existing=existing,
            language=self._language,
        )
        try:
            raw = self._llm.suggest(request)
        except LlmTimeout as exc:
            raise AppError(504, exc.code, "Подсказки не успели прийти, попробуйте ещё раз") from exc
        except LlmRateLimited as exc:
            raise AppError(429, exc.code, "Сервис подсказок перегружен, попробуйте позже") from exc
        except LlmError as exc:
            raise AppError(503, exc.code, "Подсказки сейчас недоступны") from exc
        try:
            suggestions = parse_suggestions(raw, query, count)
        except ValueError as exc:
            raise AppError(502, "LLM_INVALID_RESPONSE", "Не удалось получить подсказки") from exc
        if not suggestions:
            raise AppError(502, "LLM_INVALID_RESPONSE", "Не удалось получить подсказки")
        return suggestions
