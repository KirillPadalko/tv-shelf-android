"""Тесты чистой доменной логики: слияние, сопоставление с каталогом, контракт LLM."""

import json
from uuid import uuid4

import pytest

from app.catalog.base import CatalogEntry
from app.domain.matching import best_match, normalize_title
from app.domain.merge import Candidate, ItemState, plan_merge, progress
from app.domain.types import MediaType, Operation, WatchStatus
from app.llm.base import LlmRequest
from app.llm.demo import DemoLlmProvider
from app.services.generation import InvalidLlmResponse, parse_llm_result
from tests.conftest import entry, llm_json


def state(title: str, year: int, **kw) -> ItemState:
    return ItemState(uuid4(), ("demo", f"{title.lower()}-{year}"), title, year, **kw)


def cand(title: str, year: int, pos: int = 1) -> Candidate:
    return Candidate(("demo", f"{title.lower()}-{year}"), title, year, "причина", pos)


# ----------------------------------------------------------------- plan_merge
def test_create_adds_everything_in_order():
    plan = plan_merge(Operation.CREATE, [], [cand("B", 1990, 2), cand("A", 1985, 1)])
    assert [c.title for c in plan.added] == ["A", "B"]
    assert plan.removed == []


def test_append_never_removes_and_skips_existing():
    current = [state("A", 1985, is_pinned=True), state("B", 1990)]
    plan = plan_merge(Operation.APPEND, current, [cand("A", 1985, 1), cand("C", 1995, 2)])
    assert [c.title for c in plan.added] == ["C"]
    assert [s.reason for s in plan.skipped] == ["already_present"]
    assert plan.removed == []
    assert len(plan.kept) == 2


def test_user_excluded_item_is_never_readded():
    current = [state("A", 1985, is_excluded=True)]
    for op in (Operation.APPEND, Operation.REFINE, Operation.REBUILD):
        plan = plan_merge(op, current, [cand("A", 1985)])
        assert plan.added == []
        assert plan.skipped[0].reason == "user_excluded"


def test_rebuild_proposes_removal_but_never_for_pinned_or_excluded():
    pinned = state("P", 1980, is_pinned=True)
    gone = state("G", 1981, watch_status=WatchStatus.WATCHED)
    excluded = state("X", 1982, is_excluded=True)
    kept = state("K", 1983)
    plan = plan_merge(Operation.REBUILD, [pinned, gone, excluded, kept], [cand("K", 1983)])
    assert [r.item_id for r in plan.removed] == [gone.item_id]
    assert plan.removed[0].watched is True
    assert pinned.key in plan.kept and kept.key in plan.kept
    assert excluded.key not in plan.kept


def test_refine_removals_are_proposals_that_skip_pinned():
    a, b = state("A", 1985, is_pinned=True), state("B", 1990)
    plan = plan_merge(Operation.REFINE, [a, b], [], {a.key: "мрачно", b.key: "мрачно"})
    assert [r.item_id for r in plan.removed] == [b.item_id]


def test_limit_caps_new_items():
    plan = plan_merge(Operation.APPEND, [], [cand(f"T{i}", 2000 + i, i) for i in range(5)], limit=2)
    assert len(plan.added) == 2
    assert [s.reason for s in plan.skipped] == ["limit"] * 3


def test_duplicate_candidates_are_collapsed():
    plan = plan_merge(Operation.CREATE, [], [cand("A", 1985, 1), cand("A", 1985, 2)])
    assert len(plan.added) == 1
    assert plan.skipped[0].reason == "duplicate"


def test_progress_ignores_excluded_in_denominator():
    items = [
        state("A", 1985, watch_status=WatchStatus.WATCHED),
        state("B", 1990),
        state("C", 1995, is_excluded=True, watch_status=WatchStatus.WATCHED),
    ]
    assert progress(items) == (1, 2)
    assert progress([]) == (0, 0)


# ------------------------------------------------------------------- matching
def test_normalize_title_handles_case_accents_articles():
    assert normalize_title("The Princess Bride") == normalize_title("princess bride!")
    assert normalize_title("Amélie") == "amelie"


def test_best_match_requires_year_and_title():
    entries = [entry("Alpha", 1985), entry("Alpha", 2015)]
    assert best_match("Alpha", 1985, MediaType.MOVIE, entries).entry.release_year == 1985
    assert best_match("Alpha", 1950, MediaType.MOVIE, entries).reason == "year_mismatch"
    assert best_match("Omega", 1985, MediaType.MOVIE, entries).reason == "not_found"


def test_best_match_reports_ambiguity():
    a = CatalogEntry("tmdb", "movie:1", MediaType.MOVIE, "Twin", None, 2000)
    b = CatalogEntry("tmdb", "movie:2", MediaType.MOVIE, "Twin", None, 2000)
    result = best_match("Twin", 2000, MediaType.MOVIE, [a, b])
    assert result.entry is None and result.reason == "ambiguous"


def test_movie_and_tv_are_not_interchangeable_but_animation_is_flexible():
    tv = CatalogEntry("demo", "x", MediaType.TV, "Show", None, 2010)
    assert best_match("Show", 2010, MediaType.MOVIE, [tv]).reason == "type_mismatch"
    anim = CatalogEntry("demo", "y", MediaType.ANIMATION, "Toon", None, 2010)
    assert best_match("Toon", 2010, MediaType.MOVIE, [anim]).entry is anim


# ---------------------------------------------------------------- LLM contract
def test_parse_accepts_fenced_json():
    raw = "Вот ответ:\n```json\n" + llm_json([("Alpha", 1985)]) + "\n```"
    assert parse_llm_result(raw).items[0].title == "Alpha"


@pytest.mark.parametrize(
    "mutate, fragment",
    [
        (lambda d: d.update(items=[]), "items"),
        (lambda d: d.update(extra_field=1), "extra_field"),
        (lambda d: d["items"][0].update(year=1700), "year"),
        (lambda d: d["items"][0].update(media_type="documentary"), "media_type"),
        (lambda d: d["items"][0].update(relevance_reason=""), "relevance_reason"),
        (lambda d: d["items"][0].update(rating=9.1), "rating"),  # LLM не вправе давать рейтинги
        (lambda d: d["interpreted_criteria"].update(year_from=2000, year_to=1990), "year_from"),
        (lambda d: d.update(collection_title=""), "collection_title"),
    ],
)
def test_parse_rejects_contract_violations(mutate, fragment):
    data = json.loads(llm_json([("Alpha", 1985)]))
    mutate(data)
    with pytest.raises(InvalidLlmResponse) as exc:
        parse_llm_result(json.dumps(data))
    assert fragment in str(exc.value)


def test_parse_rejects_duplicate_positions_and_garbage():
    data = json.loads(llm_json([("Alpha", 1985), ("Beta", 1990)]))
    data["items"][1]["position"] = 1
    with pytest.raises(InvalidLlmResponse):
        parse_llm_result(json.dumps(data))
    for garbage in ["", "no json here", "{broken", "[1, 2]"]:
        with pytest.raises(InvalidLlmResponse):
            parse_llm_result(garbage)


# ------------------------------------------------------------------ demo LLM
def test_demo_llm_respects_years_types_and_exclusions():
    req = LlmRequest(Operation.CREATE, "Что-нибудь доброе из американских фильмов 80–90-х", 8)
    result = parse_llm_result(DemoLlmProvider().generate(req))
    assert result.interpreted_criteria.year_from == 1980
    assert result.interpreted_criteria.year_to == 1999
    assert all(1980 <= i.year <= 1999 for i in result.items)
    assert "демо" in result.items[0].relevance_reason.lower()  # честная пометка


def test_demo_llm_cannot_return_empty_contract():
    req = LlmRequest(Operation.CREATE, "абракадабра", 5)
    assert parse_llm_result(DemoLlmProvider().generate(req)).items
