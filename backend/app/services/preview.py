"""Сериализация предпросмотра генерации (хранится в generation_jobs.preview)."""

from app.catalog.base import CatalogEntry, RatingData
from app.domain.merge import MediaKey
from app.domain.types import DataOrigin, MediaType, Operation
from app.services.generation import PipelineOutput


def key_str(key: MediaKey) -> str:
    return f"{key[0]}:{key[1]}"


def entry_to_dict(e: CatalogEntry) -> dict:
    return {
        "source": e.source,
        "source_id": e.source_id,
        "media_type": e.media_type.value,
        "title": e.title,
        "original_title": e.original_title,
        "release_year": e.release_year,
        "overview": e.overview,
        "poster_path": e.poster_path,
        "backdrop_path": e.backdrop_path,
        "genres": list(e.genres),
        "runtime": e.runtime,
        "countries": list(e.countries),
        "external_ids": dict(e.external_ids),
        "verified": e.verified,
        "ratings": [
            {"source": r.source, "value": r.value, "scale_max": r.scale_max, "votes": r.votes}
            for r in e.ratings
        ],
    }


def entry_from_dict(d: dict) -> CatalogEntry:
    return CatalogEntry(
        source=d["source"],
        source_id=d["source_id"],
        media_type=MediaType(d["media_type"]),
        title=d["title"],
        original_title=d.get("original_title"),
        release_year=d.get("release_year"),
        overview=d.get("overview"),
        poster_path=d.get("poster_path"),
        backdrop_path=d.get("backdrop_path"),
        genres=tuple(d.get("genres", ())),
        runtime=d.get("runtime"),
        countries=tuple(d.get("countries", ())),
        external_ids=dict(d.get("external_ids", {})),
        verified=bool(d.get("verified", False)),
        ratings=tuple(
            RatingData(r["source"], r["value"], r["scale_max"], r.get("votes"))
            for r in d.get("ratings", ())
        ),
    )


def build_preview(operation: Operation, out: PipelineOutput, origin: DataOrigin) -> dict:
    return {
        "operation": operation.value,
        "data_origin": origin.value,
        "is_demo": origin == DataOrigin.DEMO,
        "collection_title": out.title,
        "description": out.description,
        "criteria": out.criteria,
        "added": [
            {
                "key": key_str(c.key),
                "position": c.position,
                "relevance_reason": c.reason,
                "entry": entry_to_dict(out.entries[c.key]),
            }
            for c in out.plan.added
        ],
        "removed": [
            {
                "item_id": str(r.item_id),
                "title": r.title,
                "year": r.year,
                "reason": r.reason,
                "watched": r.watched,
            }
            for r in out.plan.removed
        ],
        "kept_count": len(out.plan.kept),
        "skipped": [
            {"title": s.title, "year": s.year, "reason": s.reason} for s in out.plan.skipped
        ],
        "rejected": [{"title": r.title, "year": r.year, "reason": r.reason} for r in out.rejected],
        "warnings": out.warnings,
        "llm_calls": out.llm_calls,
    }
