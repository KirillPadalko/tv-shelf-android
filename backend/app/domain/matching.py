"""Сопоставление кандидата LLM с записью каталога. Чистая логика без I/O."""

import re
import unicodedata
from dataclasses import dataclass
from difflib import SequenceMatcher
from typing import Protocol

from app.domain.types import MediaType

TITLE_THRESHOLD = 0.9
AMBIGUITY_MARGIN = 0.03


class Matchable(Protocol):
    media_type: MediaType
    title: str
    original_title: str | None
    release_year: int | None
    genres: tuple[str, ...]
    source: str
    source_id: str


@dataclass(frozen=True)
class MatchResult:
    entry: Matchable | None
    reason: str  # "ok" | "not_found" | "ambiguous" | "year_mismatch" | "type_mismatch"


def normalize_title(value: str) -> str:
    decomposed = unicodedata.normalize("NFKD", value.casefold())
    stripped = "".join(c for c in decomposed if not unicodedata.combining(c))
    stripped = stripped.replace("&", " and ")
    stripped = re.sub(r"[^\w\s]", " ", stripped)
    stripped = re.sub(r"^(the|a|an)\s+", "", stripped.strip())
    return re.sub(r"\s+", " ", stripped).strip()


def title_similarity(candidate: str, entry_titles: list[str]) -> float:
    cand = normalize_title(candidate)
    if not cand:
        return 0.0
    best = 0.0
    for t in entry_titles:
        norm = normalize_title(t)
        if not norm:
            continue
        if norm == cand:
            return 1.0
        best = max(best, SequenceMatcher(None, cand, norm).ratio())
    return best


def types_compatible(requested: MediaType, entry: Matchable) -> bool:
    if requested == entry.media_type:
        return True
    # Анимация пересекается с movie и tv: LLM нередко называет мультфильм просто movie,
    # а анимационный сериал — tv. Фильм и сериал между собой не взаимозаменяемы.
    return MediaType.ANIMATION in (requested, entry.media_type) or "Animation" in entry.genres


def year_ok(candidate_year: int | None, entry_year: int | None, tolerance: int = 1) -> bool:
    if candidate_year is None or entry_year is None:
        return True
    return abs(candidate_year - entry_year) <= tolerance


def best_match(
    title: str,
    year: int | None,
    media_type: MediaType,
    entries: list[Matchable],
) -> MatchResult:
    """Выбирает единственное уверенное совпадение или объясняет, почему его нет."""
    if not entries:
        return MatchResult(None, "not_found")

    scored: list[tuple[float, Matchable]] = []
    saw_title_match = False
    saw_year_mismatch = False
    saw_type_mismatch = False
    for entry in entries:
        sim = title_similarity(title, [entry.title, entry.original_title or ""])
        if sim < TITLE_THRESHOLD:
            continue
        saw_title_match = True
        if not year_ok(year, entry.release_year):
            saw_year_mismatch = True
            continue
        if not types_compatible(media_type, entry):
            saw_type_mismatch = True
            continue
        exact_year = year is not None and entry.release_year == year
        scored.append((sim + (0.02 if exact_year else 0.0), entry))

    if not scored:
        if not saw_title_match:
            return MatchResult(None, "not_found")
        if saw_year_mismatch:
            return MatchResult(None, "year_mismatch")
        if saw_type_mismatch:
            return MatchResult(None, "type_mismatch")
        return MatchResult(None, "not_found")

    scored.sort(key=lambda p: p[0], reverse=True)
    top_score, top = scored[0]
    for score, other in scored[1:]:
        same = (other.source, other.source_id) == (top.source, top.source_id)
        if not same and top_score - score < AMBIGUITY_MARGIN:
            return MatchResult(None, "ambiguous")
    return MatchResult(top, "ok")
