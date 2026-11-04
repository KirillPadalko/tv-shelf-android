"""Правила слияния результата генерации с текущей коллекцией. Чистая логика без I/O.

Главный инвариант: ручные правки пользователя (закрепление, исключение, статус просмотра,
порядок) не теряются при повторной генерации. Удаление существующих элементов
только предлагается (`removed`) и применяется после явного подтверждения.
"""

from dataclasses import dataclass, field
from uuid import UUID

from app.domain.types import Operation, WatchStatus

MediaKey = tuple[str, str]  # (source, source_id)


@dataclass(frozen=True)
class ItemState:
    item_id: UUID
    key: MediaKey
    title: str
    year: int | None
    watch_status: WatchStatus = WatchStatus.UNWATCHED
    is_pinned: bool = False
    is_excluded: bool = False
    sort_order: int = 0


@dataclass(frozen=True)
class Candidate:
    key: MediaKey
    title: str
    year: int | None
    reason: str
    position: int


@dataclass(frozen=True)
class Removal:
    item_id: UUID
    title: str
    year: int | None
    reason: str
    watched: bool


@dataclass(frozen=True)
class Skipped:
    title: str
    year: int | None
    reason: str  # "already_present" | "user_excluded" | "duplicate" | "limit"


@dataclass
class Plan:
    added: list[Candidate] = field(default_factory=list)
    kept: list[MediaKey] = field(default_factory=list)
    removed: list[Removal] = field(default_factory=list)
    skipped: list[Skipped] = field(default_factory=list)


def plan_merge(
    operation: Operation,
    current: list[ItemState],
    candidates: list[Candidate],
    removal_proposals: dict[MediaKey, str] | None = None,
    limit: int | None = None,
) -> Plan:
    """Строит план изменений.

    - create: всё из candidates добавляется.
    - append / refine: добавляются только новые; существующие не трогаются. refine может
      приложить `removal_proposals` (LLM + детерминированные проверки) — это лишь предложение.
    - rebuild: candidates — полная новая версия. Существующие активные элементы, которых в
      ней нет, предлагаются к удалению; закреплённые не предлагаются никогда.

    Исключённые пользователем произведения никогда не возвращаются автоматически.
    """
    plan = Plan()
    by_key = {i.key: i for i in current}
    seen: set[MediaKey] = set()
    removal_proposals = removal_proposals or {}

    for cand in sorted(candidates, key=lambda c: c.position):
        if cand.key in seen:
            plan.skipped.append(Skipped(cand.title, cand.year, "duplicate"))
            continue
        seen.add(cand.key)
        existing = by_key.get(cand.key)
        if existing is not None and existing.is_excluded:
            plan.skipped.append(Skipped(cand.title, cand.year, "user_excluded"))
        elif existing is not None:
            if operation != Operation.REBUILD:
                plan.skipped.append(Skipped(cand.title, cand.year, "already_present"))
        elif limit is not None and len(plan.added) >= limit:
            plan.skipped.append(Skipped(cand.title, cand.year, "limit"))
        else:
            plan.added.append(cand)

    if operation == Operation.REBUILD:
        new_keys = {c.key for c in candidates}
        for item in current:
            if item.is_excluded or item.is_pinned or item.key in new_keys:
                continue
            plan.removed.append(
                Removal(
                    item.item_id,
                    item.title,
                    item.year,
                    removal_proposals.get(item.key, "Нет в новой версии подборки"),
                    item.watch_status == WatchStatus.WATCHED,
                )
            )
    elif operation == Operation.REFINE:
        for key, reason in removal_proposals.items():
            item = by_key.get(key)
            if item is None or item.is_excluded or item.is_pinned:
                continue
            plan.removed.append(
                Removal(
                    item.item_id,
                    item.title,
                    item.year,
                    reason,
                    item.watch_status == WatchStatus.WATCHED,
                )
            )

    removed_ids = {r.item_id for r in plan.removed}
    plan.kept = [i.key for i in current if not i.is_excluded and i.item_id not in removed_ids]
    return plan


def progress(items: list[ItemState]) -> tuple[int, int]:
    """(просмотрено, всего активных). Исключённые не входят в знаменатель."""
    active = [i for i in items if not i.is_excluded]
    watched = sum(1 for i in active if i.watch_status == WatchStatus.WATCHED)
    return watched, len(active)
