"""Преобразование ORM-моделей в ответы API. Здесь же строятся URL изображений."""

from app.catalog.base import MovieCatalogProvider
from app.domain.types import DataOrigin, WatchStatus
from app.models.entities import Collection, CollectionItem, MediaItem
from app.schemas.api import (
    CollectionDetail,
    CollectionItemOut,
    CollectionSummary,
    MediaItemOut,
    RatingOut,
)


def _image(media: MediaItem, catalog: MovieCatalogProvider, kind: str) -> str | None:
    # URL строится из относительного пути при каждой выдаче и нигде не хранится.
    if media.source != catalog.name:
        return None
    path = media.poster_path if kind == "poster" else media.backdrop_path
    return catalog.image_url(path, kind)  # type: ignore[arg-type]


def media_out(media: MediaItem, catalog: MovieCatalogProvider) -> MediaItemOut:
    return MediaItemOut(
        id=media.id,
        source=media.source,
        source_id=media.source_id,
        media_type=media.media_type,
        title=media.title,
        original_title=media.original_title,
        release_year=media.release_year,
        overview=media.overview,
        poster_url=_image(media, catalog, "poster"),
        backdrop_url=_image(media, catalog, "backdrop"),
        genres=list(media.genres),
        runtime=media.runtime,
        countries=list(media.countries),
        verified=media.verified,
        is_demo=media.source == "demo",
        ratings=[RatingOut.model_validate(r) for r in media.ratings],
    )


def item_out(item: CollectionItem, catalog: MovieCatalogProvider) -> CollectionItemOut:
    return CollectionItemOut(
        id=item.id,
        media=media_out(item.media_item, catalog),
        sort_order=item.sort_order,
        watch_status=item.watch_status,
        is_pinned=item.is_pinned,
        is_excluded=item.is_excluded,
        relevance_reason=item.relevance_reason,
        added_by=item.added_by,
    )


def _active(collection: Collection) -> list[CollectionItem]:
    return sorted((i for i in collection.items if not i.is_excluded), key=lambda i: i.sort_order)


def summary_out(collection: Collection, catalog: MovieCatalogProvider) -> CollectionSummary:
    active = _active(collection)
    posters = []
    for item in active:
        url = _image(item.media_item, catalog, "poster")
        if url:
            posters.append(url)
        if len(posters) == 3:
            break
    return CollectionSummary(
        id=collection.id,
        title=collection.title,
        description=collection.description,
        is_pinned=collection.is_pinned,
        sort_order=collection.sort_order,
        data_origin=collection.data_origin,
        is_demo=collection.data_origin == DataOrigin.DEMO,
        item_count=len(active),
        watched_count=sum(1 for i in active if i.watch_status == WatchStatus.WATCHED),
        cover_posters=posters,
        version=collection.version,
        updated_at=collection.updated_at,
    )


def detail_out(
    collection: Collection,
    catalog: MovieCatalogProvider,
    status: WatchStatus | None = None,
    include_excluded: bool = False,
) -> CollectionDetail:
    items = sorted(collection.items, key=lambda i: i.sort_order)
    if not include_excluded:
        items = [i for i in items if not i.is_excluded]
    if status is not None:
        items = [i for i in items if i.watch_status == status]
    base = summary_out(collection, catalog)
    return CollectionDetail(
        **base.model_dump(),
        original_prompt=collection.original_prompt,
        current_prompt=collection.current_prompt,
        items=[item_out(i, catalog) for i in items],
    )
