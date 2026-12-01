from dataclasses import dataclass, field
from typing import Protocol

from app.domain.types import MediaType, Operation


class LlmError(Exception):
    code = "LLM_UNAVAILABLE"


class LlmTimeout(LlmError):
    code = "LLM_TIMEOUT"


class LlmRateLimited(LlmError):
    code = "LLM_RATE_LIMITED"

    def __init__(self, message: str = "rate limited", retry_after: float | None = None) -> None:
        super().__init__(message)
        self.retry_after = retry_after


class LlmUnavailable(LlmError):
    code = "LLM_UNAVAILABLE"


@dataclass(frozen=True)
class KnownTitle:
    title: str
    year: int | None
    pinned: bool = False


@dataclass(frozen=True)
class LlmRequest:
    operation: Operation
    prompt: str  # исходный запрос + накопленные уточнения
    count: int
    instruction: str | None = None  # текст уточнения для refine
    media_types: tuple[MediaType, ...] = ()
    year_from: int | None = None
    year_to: int | None = None
    constraints: str | None = None
    existing: tuple[KnownTitle, ...] = ()  # уже есть в коллекции
    excluded: tuple[KnownTitle, ...] = ()  # исключены пользователем: не предлагать
    avoid: tuple[str, ...] = ()  # названия, отклонённые на прошлой попытке (добор)
    language: str = "ru"
    validation_error: str | None = None  # ошибка прошлого ответа, если это повтор
    extras: dict[str, str] = field(default_factory=dict)


@dataclass(frozen=True)
class SuggestRequest:
    """Запрос подсказок: как дополнить или уточнить то, что пользователь уже ввёл."""

    operation: Operation
    query: str  # что введено сейчас (может быть пустым)
    count: int
    collection_title: str | None = None
    existing: tuple[KnownTitle, ...] = ()  # несколько произведений из коллекции — для контекста
    language: str = "ru"


class LlmProvider(Protocol):
    name: str
    is_demo: bool

    def generate(self, request: LlmRequest) -> str:
        """Возвращает сырой текст ответа модели (ожидается JSON по контракту LlmResult)."""

    def suggest(self, request: SuggestRequest) -> str:
        """Короткий вызов: сырой текст ответа с JSON {"suggestions": [...]}."""
