"""Пайплайн генерации подборки (без HTTP и без БД).

Принимает состояние коллекции как значения (`ItemState`), возвращает `PipelineOutput` —
предпросмотр изменений. Запись в БД выполняет `services.jobs` / `services.collections`.
"""

import json
import logging
import re
import time
from collections.abc import Callable
from dataclasses import dataclass, field, replace

from pydantic import ValidationError

from app.catalog.base import CatalogEntry, CatalogError, CatalogUnavailable, MovieCatalogProvider
from app.domain.matching import best_match, normalize_title
from app.domain.merge import Candidate, ItemState, MediaKey, Plan, plan_merge
from app.domain.types import MediaType, Operation
from app.llm.base import (
    KnownTitle,
    LlmError,
    LlmProvider,
    LlmRateLimited,
    LlmRequest,
    LlmTimeout,
)
from app.schemas.llm_contract import LlmItem, LlmResult

log = logging.getLogger(__name__)

DEFAULT_COUNT = {
    Operation.CREATE: 12,
    Operation.APPEND: 5,
    Operation.REFINE: 5,
    Operation.REBUILD: 12,
}
MAX_TOPUP_ROUNDS = 3
MAX_RETRY_SLEEP = 20.0


class PipelineError(Exception):
    def __init__(self, code: str, message: str) -> None:
        super().__init__(message)
        self.code = code
        self.message = message


class InvalidLlmResponse(Exception):
    pass


@dataclass(frozen=True)
class GenerationParams:
    count: int | None = None
    media_types: tuple[MediaType, ...] = ()
    year_from: int | None = None
    year_to: int | None = None
    constraints: str | None = None


@dataclass(frozen=True)
class PipelineInput:
    operation: Operation
    prompt: str  # текущий запрос коллекции (исходный + уточнения)
    params: GenerationParams = GenerationParams()
    instruction: str | None = None
    current: tuple[ItemState, ...] = ()
    language: str = "ru"


@dataclass(frozen=True)
class Rejected:
    title: str
    year: int | None
    reason: str


@dataclass
class PipelineOutput:
    title: str
    description: str
    criteria: dict
    entries: dict[MediaKey, CatalogEntry]
    plan: Plan
    rejected: list[Rejected] = field(default_factory=list)
    warnings: list[str] = field(default_factory=list)
    llm_calls: int = 0


class _Budget:
    def __init__(self, limit: int) -> None:
        self.left = limit
        self.used = 0

    def take(self) -> None:
        if self.left <= 0:
            raise PipelineError("LLM_BUDGET_EXHAUSTED", "Превышено число обращений к LLM")
        self.left -= 1
        self.used += 1


def parse_llm_result(raw: str) -> LlmResult:
    """Достаёт JSON из ответа модели и проверяет его по контракту."""
    text = raw.strip()
    fence = re.search(r"```(?:json)?\s*(.*?)```", text, flags=re.S)
    if fence:
        text = fence.group(1).strip()
    start, end = text.find("{"), text.rfind("}")
    if start == -1 or end <= start:
        raise InvalidLlmResponse("ответ не содержит JSON-объекта")
    try:
        data = json.loads(text[start : end + 1])
    except json.JSONDecodeError as exc:
        raise InvalidLlmResponse(f"невалидный JSON: {exc.msg}") from exc
    try:
        return LlmResult.model_validate(data)
    except ValidationError as exc:
        problems = "; ".join(
            f"{'.'.join(str(p) for p in e['loc'])}: {e['msg']}" for e in exc.errors()[:5]
        )
        raise InvalidLlmResponse(problems) from exc


class GenerationPipeline:
    def __init__(
        self,
        llm: LlmProvider,
        catalog: MovieCatalogProvider,
        *,
        max_calls: int = 4,
        max_items: int = 40,
        sleep: Callable[[float], None] = time.sleep,
    ) -> None:
        self._llm = llm
        self._catalog = catalog
        self._max_calls = max_calls
        self._max_items = max_items
        self._sleep = sleep

    # ------------------------------------------------------------------ public

    def run(self, inp: PipelineInput) -> PipelineOutput:
        count = min(inp.params.count or DEFAULT_COUNT[inp.operation], self._max_items)
        budget = _Budget(self._max_calls)
        current_active = [i for i in inp.current if not i.is_excluded]
        excluded = [i for i in inp.current if i.is_excluded]
        # Что нельзя предлагать повторно: при rebuild — только исключённое пользователем
        # (остальное сопоставится с существующими и попадёт в «сохранено»).
        blocked_keys = {
            i.key for i in inp.current if i.is_excluded or inp.operation != Operation.REBUILD
        }

        accepted: dict[MediaKey, tuple[CatalogEntry, LlmItem]] = {}
        rejected: list[Rejected] = []
        first: LlmResult | None = None
        all_removals: list = []
        warnings: list[str] = []

        seen: set[tuple[str, int | None]] = set()  # уже рассмотренные предложения LLM

        for _ in range(MAX_TOPUP_ROUNDS):
            remaining = count - len(accepted)
            if remaining <= 0 or budget.left <= 0:
                break
            # rebuild строит полную новую версию, поэтому текущие элементы LLM не сообщаются.
            known = [] if inp.operation == Operation.REBUILD else current_active
            request = LlmRequest(
                operation=inp.operation,
                prompt=inp.prompt,
                instruction=inp.instruction,
                count=remaining,
                media_types=inp.params.media_types,
                year_from=inp.params.year_from,
                year_to=inp.params.year_to,
                constraints=inp.params.constraints,
                existing=tuple(self._known(i) for i in known)
                + tuple(KnownTitle(e.title, e.release_year) for e, _ in accepted.values()),
                excluded=tuple(self._known(i) for i in excluded),
                avoid=tuple(r.title for r in rejected),
                language=inp.language,
            )
            result = self._ask(request, budget)
            if first is None:
                first = result
                all_removals = result.removals
            constraints = self._effective_constraints(inp.params, first)

            fresh = False
            for item in sorted(result.items, key=lambda i: i.position):
                if len(accepted) >= count:
                    break
                ident = (normalize_title(item.title), item.year)
                if ident in seen:
                    continue
                seen.add(ident)
                fresh = True
                entry, why = self._verify(item)
                if entry is None:
                    rejected.append(Rejected(item.title, item.year, why))
                    continue
                key = (entry.source, entry.source_id)
                if key in accepted:
                    continue
                if key in blocked_keys:
                    continue  # уже в коллекции или исключено пользователем
                violation = self._violates(entry, constraints)
                if violation:
                    rejected.append(Rejected(item.title, item.year, violation))
                    continue
                accepted[key] = (entry, item)
            if not fresh:
                break  # LLM повторяется: ещё один запрос ничего не изменит

        if first is None:  # pragma: no cover - _ask либо вернул результат, либо бросил ошибку
            raise PipelineError("LLM_INVALID_RESPONSE", "LLM не вернула результат")
        if not accepted and inp.operation in (Operation.CREATE, Operation.APPEND):
            raise PipelineError(
                "NO_VERIFIED_RESULTS",
                "Не удалось подобрать произведения, подтверждённые каталогом. "
                "Попробуйте переформулировать запрос.",
            )
        if first.result_status != "success":
            warnings.append(
                "Модель нашла меньше подходящих произведений, чем просили, и не стала добирать неподходящие."
            )
        if len(accepted) < count:
            warnings.append(f"Подтверждено {len(accepted)} из {count} запрошенных произведений.")

        candidates = [
            Candidate(key, entry.title, entry.release_year, item.relevance_reason, pos + 1)
            for pos, (key, (entry, item)) in enumerate(accepted.items())
        ]
        constraints = self._effective_constraints(inp.params, first)
        proposals = self._removal_proposals(inp, first_removals=all_removals, c=constraints)
        plan = plan_merge(inp.operation, list(inp.current), candidates, proposals, limit=count)

        return PipelineOutput(
            title=first.collection_title,
            description=first.description,
            criteria=first.interpreted_criteria.model_dump(mode="json"),
            entries={k: e for k, (e, _) in accepted.items()},
            plan=plan,
            rejected=rejected,
            warnings=warnings,
            llm_calls=budget.used,
        )

    # --------------------------------------------------------------- internals

    @staticmethod
    def _known(item: ItemState) -> KnownTitle:
        return KnownTitle(item.title, item.year, item.is_pinned)

    def _ask(self, request: LlmRequest, budget: _Budget) -> LlmResult:
        error: str | None = None
        for _ in range(2):  # одна попытка + один повтор при невалидном ответе
            budget.take()
            req = request if error is None else _with_error(request, error)
            raw = self._generate(req, budget)
            try:
                return parse_llm_result(raw)
            except InvalidLlmResponse as exc:
                log.warning("LLM returned invalid response: %s", exc)
                error = str(exc)
        raise PipelineError("LLM_INVALID_RESPONSE", f"LLM вернула некорректный ответ: {error}")

    def _generate(self, request: LlmRequest, budget: _Budget) -> str:
        try:
            return self._llm.generate(request)
        except LlmTimeout as exc:
            raise PipelineError(exc.code, "LLM не ответила вовремя") from exc
        except LlmRateLimited as exc:
            if budget.left <= 0:
                raise PipelineError(exc.code, "Превышен лимит запросов LLM") from exc
            self._sleep(min(exc.retry_after or 2.0, MAX_RETRY_SLEEP))
            return self._retry_once(request, budget)
        except LlmError as exc:
            if budget.left <= 0:
                raise PipelineError(exc.code, "LLM недоступна") from exc
            return self._retry_once(request, budget)

    def _retry_once(self, request: LlmRequest, budget: _Budget) -> str:
        budget.take()
        try:
            return self._llm.generate(request)
        except LlmError as exc:
            raise PipelineError(exc.code, "LLM недоступна или превышен лимит запросов") from exc

    def _verify(self, item: LlmItem) -> tuple[CatalogEntry | None, str]:
        """Ищет произведение по названию на языке пользователя, затем по оригинальному."""
        try:
            names = [item.title]
            if item.original_title and normalize_title(item.original_title) != normalize_title(
                item.title
            ):
                names.append(item.original_title)
            match = None
            for name in names:
                found = self._catalog.search(name, item.year, item.media_type)
                match = best_match(name, item.year, item.media_type, found)
                if match.entry is not None:
                    break
            if match is None or match.entry is None:
                return None, match.reason if match else "not_found"
            entry = self._catalog.details(match.entry.source_id, match.entry.media_type)
        except CatalogUnavailable as exc:
            raise PipelineError("CATALOG_UNAVAILABLE", "Каталог недоступен") from exc
        except CatalogError as exc:
            raise PipelineError("CATALOG_ERROR", "Ошибка каталога") from exc
        return entry, "ok"

    @staticmethod
    def _effective_constraints(
        params: GenerationParams, result: LlmResult
    ) -> tuple[int | None, int | None, tuple[MediaType, ...]]:
        """Явные параметры пользователя важнее трактовки LLM."""
        crit = result.interpreted_criteria
        return (
            params.year_from or crit.year_from,
            params.year_to or crit.year_to,
            params.media_types or tuple(crit.media_types),
        )

    @staticmethod
    def _violates(entry: CatalogEntry, c: tuple) -> str | None:
        year_from, year_to, types = c
        if entry.release_year is not None:
            if year_from and entry.release_year < year_from:
                return "year_out_of_range"
            if year_to and entry.release_year > year_to:
                return "year_out_of_range"
        if types and entry.media_type not in types:
            return "type_not_requested"
        return None

    def _removal_proposals(
        self, inp: PipelineInput, first_removals: list, c: tuple
    ) -> dict[MediaKey, str]:
        if inp.operation not in (Operation.REFINE, Operation.REBUILD):
            return {}
        active = [i for i in inp.current if not i.is_excluded]
        by_title = {(normalize_title(i.title), i.year): i for i in active}
        out: dict[MediaKey, str] = {}
        for r in first_removals:
            item = by_title.get((normalize_title(r.title), r.year))
            if item is None and r.year is None:  # год не указан — ищем по названию
                item = next(
                    (i for i in active if normalize_title(i.title) == normalize_title(r.title)),
                    None,
                )
            if item and not item.is_pinned:
                out[item.key] = r.reason
        if inp.operation == Operation.REFINE:
            year_from, year_to, _ = c
            for item in active:
                if item.is_pinned or item.year is None:
                    continue
                if (year_from and item.year < year_from) or (year_to and item.year > year_to):
                    out.setdefault(item.key, "Вне заданного периода")
        return out


def _with_error(request: LlmRequest, error: str) -> LlmRequest:
    return replace(request, validation_error=error)
