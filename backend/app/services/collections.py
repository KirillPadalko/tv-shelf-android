"""Прикладная логика коллекций: хранение, ручные правки, ревизии, применение генерации.

Версия коллекции (`version`) растёт при изменении *состава*: добавление, исключение,
возврат, закрепление элементов, применение генерации, восстановление ревизии. Смена
статуса просмотра, порядка и текстов версию не меняет — они не конфликтуют с фоновой
генерацией. `apply` сравнивает версию с той, что была при старте задачи.
"""

import base64
from uuid import UUID

from sqlalchemy import func, select
from sqlalchemy.orm import Session, selectinload

from app.domain.merge import ItemState, progress
from app.domain.types import (
    AddedBy,
    CollectionStatus,
    DataOrigin,
    JobStatus,
    Operation,
    RevisionOp,
    WatchStatus,
)
from app.errors import AppError, conflict, not_found
from app.models.entities import (
    Collection,
    CollectionItem,
    CollectionRevision,
    GenerationJob,
    MediaItem,
    Rating,
    User,
    WatchStatusEvent,
    utcnow,
)
from app.schemas.api import ApplyBody, CollectionPatch, ItemPatch
from app.services.preview import entry_from_dict


# ----------------------------------------------------------------------- users
def get_or_create_user(session: Session, install_id: str) -> User:
    user = session.scalar(select(User).where(User.install_id == install_id))
    if user is None:
        user = User(install_id=install_id)
        session.add(user)
        session.flush()
    return user


# ----------------------------------------------------------------- collections
def _encode_cursor(offset: int) -> str:
    return base64.urlsafe_b64encode(str(offset).encode()).decode()


def _decode_cursor(cursor: str | None) -> int:
    if not cursor:
        return 0
    try:
        return max(0, int(base64.urlsafe_b64decode(cursor.encode()).decode()))
    except ValueError:
        raise AppError(422, "INVALID_CURSOR", "Некорректный cursor") from None


def list_collections(
    session: Session, user: User, limit: int, cursor: str | None
) -> tuple[list[Collection], str | None]:
    offset = _decode_cursor(cursor)
    rows = session.scalars(
        select(Collection)
        .where(Collection.user_id == user.id, Collection.deleted_at.is_(None))
        .options(selectinload(Collection.items))
        .order_by(Collection.is_pinned.desc(), Collection.sort_order, Collection.created_at.desc())
        .offset(offset)
        .limit(limit + 1)
    ).all()
    next_cursor = _encode_cursor(offset + limit) if len(rows) > limit else None
    return list(rows[:limit]), next_cursor


def get_collection(
    session: Session, user: User, collection_id: UUID, *, lock: bool = False
) -> Collection:
    stmt = select(Collection).where(
        Collection.id == collection_id,
        Collection.user_id == user.id,
        Collection.deleted_at.is_(None),
    )
    if lock:
        stmt = stmt.with_for_update()
    collection = session.scalar(stmt)
    if collection is None:
        raise not_found("Коллекция")
    return collection


def get_item(session: Session, collection: Collection, item_id: UUID) -> CollectionItem:
    item = session.scalar(
        select(CollectionItem).where(
            CollectionItem.id == item_id, CollectionItem.collection_id == collection.id
        )
    )
    if item is None:
        raise not_found("Элемент коллекции")
    return item


def item_states(collection: Collection) -> list[ItemState]:
    return [
        ItemState(
            item_id=i.id,
            key=(i.media_item.source, i.media_item.source_id),
            title=i.media_item.title,
            year=i.media_item.release_year,
            watch_status=i.watch_status,
            is_pinned=i.is_pinned,
            is_excluded=i.is_excluded,
            sort_order=i.sort_order,
        )
        for i in collection.items
    ]


def collection_progress(collection: Collection) -> tuple[int, int]:
    return progress(item_states(collection))


def patch_collection(
    session: Session, collection: Collection, patch: CollectionPatch, if_match: int | None
) -> Collection:
    if if_match is not None and if_match != collection.version:
        raise conflict("VERSION_CONFLICT", "Коллекция была изменена. Обновите данные.")
    data = patch.model_dump(exclude_unset=True)
    for field in ("title", "description", "is_pinned"):
        if field in data and data[field] is not None:
            setattr(collection, field, data[field])
    collection.updated_at = utcnow()
    session.flush()
    return collection


def soft_delete(session: Session, collection: Collection) -> None:
    collection.deleted_at = utcnow()
    session.flush()


def reorder_collections(session: Session, user: User, ids: list[UUID]) -> None:
    owned = {
        c.id: c
        for c in session.scalars(
            select(Collection).where(Collection.user_id == user.id, Collection.deleted_at.is_(None))
        )
    }
    unknown = [i for i in ids if i not in owned]
    if unknown:
        raise AppError(422, "UNKNOWN_IDS", "Список содержит чужие или несуществующие коллекции")
    for position, cid in enumerate(ids):
        owned[cid].sort_order = position
    session.flush()


# ----------------------------------------------------------------------- items
def _bump(collection: Collection) -> None:
    collection.version += 1
    collection.updated_at = utcnow()


def _next_sort_order(collection: Collection) -> int:
    return max((i.sort_order for i in collection.items), default=-1) + 1


def add_manual_item(
    session: Session, collection: Collection, media_item_id: UUID
) -> CollectionItem:
    media = session.get(MediaItem, media_item_id)
    if media is None:
        raise not_found("Произведение")
    if media.source == "demo" and collection.data_origin != DataOrigin.DEMO:
        raise conflict("ORIGIN_MISMATCH", "Нельзя смешивать демо-данные и реальные")
    existing = session.scalar(
        select(CollectionItem).where(
            CollectionItem.collection_id == collection.id,
            CollectionItem.media_item_id == media_item_id,
        )
    )
    if existing is not None:
        if not existing.is_excluded:
            raise conflict("DUPLICATE_ITEM", "Произведение уже есть в коллекции")
        existing.is_excluded = False
        existing.sort_order = _next_sort_order(collection)
        _bump(collection)
        session.flush()
        return existing
    item = CollectionItem(
        collection_id=collection.id,
        media_item_id=media_item_id,
        sort_order=_next_sort_order(collection),
        added_by=AddedBy.USER,
        media_item=media,
    )
    session.add(item)
    collection.items.append(item)
    _bump(collection)
    session.flush()
    return item


def update_item(
    session: Session, collection: Collection, item: CollectionItem, patch: ItemPatch
) -> CollectionItem:
    data = patch.model_dump(exclude_unset=True)
    composition_changed = False
    if data.get("watch_status") is not None and data["watch_status"] != item.watch_status:
        session.add(
            WatchStatusEvent(
                collection_item_id=item.id,
                from_status=item.watch_status,
                to_status=data["watch_status"],
            )
        )
        item.watch_status = data["watch_status"]
    if data.get("is_pinned") is not None and data["is_pinned"] != item.is_pinned:
        item.is_pinned = data["is_pinned"]
        composition_changed = True
    if data.get("is_excluded") is not None and data["is_excluded"] != item.is_excluded:
        item.is_excluded = data["is_excluded"]
        if item.is_excluded:
            item.is_pinned = False  # исключённое не может быть закреплённым
        else:
            item.sort_order = _next_sort_order(collection)
        composition_changed = True
    if composition_changed:
        _bump(collection)
    item.updated_at = utcnow()
    session.flush()
    return item


def reorder_items(session: Session, collection: Collection, ids: list[UUID]) -> None:
    by_id = {i.id: i for i in collection.items}
    unknown = [i for i in ids if i not in by_id]
    if unknown:
        raise AppError(422, "UNKNOWN_IDS", "Список содержит элементы не из этой коллекции")
    for position, iid in enumerate(ids):
        by_id[iid].sort_order = position
    # элементы, не вошедшие в список (например, исключённые), уходят в конец, порядок сохраняется
    rest = sorted((i for i in collection.items if i.id not in ids), key=lambda i: i.sort_order)
    for offset, item in enumerate(rest):
        item.sort_order = len(ids) + offset
    collection.updated_at = utcnow()
    session.flush()


# ------------------------------------------------------------------- revisions
def snapshot(collection: Collection) -> dict:
    return {
        "title": collection.title,
        "description": collection.description,
        "current_prompt": collection.current_prompt,
        "items": [
            {
                "media_item_id": str(i.media_item_id),
                "sort_order": i.sort_order,
                "watch_status": i.watch_status.value,
                "is_pinned": i.is_pinned,
                "is_excluded": i.is_excluded,
                "relevance_reason": i.relevance_reason,
                "added_by": i.added_by.value,
            }
            for i in sorted(collection.items, key=lambda i: i.sort_order)
        ],
    }


def add_revision(
    session: Session,
    collection: Collection,
    operation: RevisionOp,
    prompt: str | None,
    changes: dict,
) -> CollectionRevision:
    number = (
        session.scalar(
            select(func.max(CollectionRevision.revision_number)).where(
                CollectionRevision.collection_id == collection.id
            )
        )
        or 0
    ) + 1
    revision = CollectionRevision(
        collection_id=collection.id,
        revision_number=number,
        operation=operation,
        prompt=prompt,
        changes=changes,
        snapshot=snapshot(collection),
    )
    session.add(revision)
    session.flush()
    return revision


def list_revisions(session: Session, collection: Collection) -> list[CollectionRevision]:
    return list(
        session.scalars(
            select(CollectionRevision)
            .where(CollectionRevision.collection_id == collection.id)
            .order_by(CollectionRevision.revision_number.desc())
        )
    )


def restore_revision(session: Session, collection: Collection, revision_id: UUID) -> Collection:
    revision = session.scalar(
        select(CollectionRevision).where(
            CollectionRevision.id == revision_id,
            CollectionRevision.collection_id == collection.id,
        )
    )
    if revision is None:
        raise not_found("Ревизия")
    snap = revision.snapshot
    # Состояние до восстановления сохраняется: само восстановление можно откатить.
    add_revision(
        session,
        collection,
        RevisionOp.MANUAL,
        "Состояние до восстановления",
        {"restore_of": revision.revision_number},
    )

    by_media = {str(i.media_item_id): i for i in collection.items}
    in_snapshot = set()
    for data in snap["items"]:
        in_snapshot.add(data["media_item_id"])
        item = by_media.get(data["media_item_id"])
        if item is None:
            item = CollectionItem(
                collection_id=collection.id,
                media_item_id=UUID(data["media_item_id"]),
                added_by=AddedBy(data["added_by"]),
                watch_status=WatchStatus(data["watch_status"]),
            )
            session.add(item)
            collection.items.append(item)
        # Статус просмотра — прогресс пользователя, а не состав подборки: не откатывается.
        item.sort_order = data["sort_order"]
        item.is_pinned = data["is_pinned"]
        item.is_excluded = data["is_excluded"]
        item.relevance_reason = data["relevance_reason"]
    for media_id, item in by_media.items():
        if media_id not in in_snapshot:
            item.is_excluded = True
            item.is_pinned = False
    collection.title = snap["title"]
    collection.description = snap["description"]
    collection.current_prompt = snap["current_prompt"]
    _bump(collection)
    session.flush()
    add_revision(
        session,
        collection,
        RevisionOp.RESTORE,
        None,
        {"restored_revision": revision.revision_number},
    )
    return collection


# ------------------------------------------------------------------ generation
def upsert_media(session: Session, entry_data: dict) -> MediaItem:
    entry = entry_from_dict(entry_data)
    media = session.scalar(
        select(MediaItem).where(
            MediaItem.source == entry.source, MediaItem.source_id == entry.source_id
        )
    )
    if media is None:
        media = MediaItem(source=entry.source, source_id=entry.source_id)
        session.add(media)
    media.media_type = entry.media_type
    media.title = entry.title
    media.original_title = entry.original_title
    media.release_year = entry.release_year
    media.overview = entry.overview
    media.poster_path = entry.poster_path
    media.backdrop_path = entry.backdrop_path
    media.genres = list(entry.genres)
    media.runtime = entry.runtime
    media.countries = list(entry.countries)
    media.external_ids = dict(entry.external_ids)
    media.verified = entry.verified
    media.metadata_updated_at = utcnow()
    session.flush()
    existing = {r.source: r for r in media.ratings}
    for rating in entry.ratings:
        row = existing.get(rating.source)
        if row is None:
            row = Rating(media_item_id=media.id, source=rating.source)
            session.add(row)
            media.ratings.append(row)
        row.value, row.scale_max, row.votes = rating.value, rating.scale_max, rating.votes
        row.fetched_at = utcnow()
    session.flush()
    return media


def apply_generation(
    session: Session, user: User, job: GenerationJob, body: ApplyBody
) -> Collection:
    if job.status != JobStatus.READY or job.preview is None:
        raise conflict("JOB_NOT_READY", f"Результат нельзя применить в статусе {job.status.value}")
    preview = job.preview
    origin = DataOrigin(preview["data_origin"])

    exclude_added = set(body.exclude_added)
    added = [a for a in preview["added"] if a["key"] not in exclude_added]
    if job.operation == Operation.CREATE:
        if not added:
            raise AppError(422, "NOTHING_TO_APPLY", "В подборке не осталось произведений")
        collection = _create_collection(session, user, job, preview, origin)
        revision_op, removed_count = RevisionOp.CREATE, 0
    else:
        collection = get_collection(session, user, job.collection_id, lock=True)
        if collection.version != job.base_version:
            raise conflict(
                "VERSION_CONFLICT", "Коллекция изменилась после запуска генерации. Повторите."
            )
        if collection.data_origin != origin:
            raise conflict("ORIGIN_MISMATCH", "Нельзя смешивать демо-данные и реальные")
        # Состояние до применения: позволяет отменить результат неудачной генерации.
        add_revision(
            session,
            collection,
            RevisionOp.MANUAL,
            None,
            {"before_operation": job.operation.value, "job_id": str(job.id)},
        )
        removed_count = _remove_accepted(collection, preview, body.accepted_removals)
        revision_op = RevisionOp[job.operation.name]
        if job.operation == Operation.REFINE and job.prompt:
            collection.current_prompt = f"{collection.current_prompt}\nУточнение: {job.prompt}"

    for entry in added:
        media = upsert_media(session, entry["entry"])
        _add_llm_item(session, collection, media, entry["relevance_reason"])

    _bump(collection)
    job.status = JobStatus.APPLIED
    job.collection_id = collection.id
    session.flush()
    add_revision(
        session,
        collection,
        revision_op,
        job.prompt or None,
        {"added": [a["key"] for a in added], "removed": removed_count, "job_id": str(job.id)},
    )
    return collection


def _create_collection(
    session: Session, user: User, job: GenerationJob, preview: dict, origin: DataOrigin
) -> Collection:
    lowest = session.scalar(
        select(func.min(Collection.sort_order)).where(Collection.user_id == user.id)
    )
    collection = Collection(
        user_id=user.id,
        title=preview["collection_title"],
        description=preview["description"],
        original_prompt=job.prompt,
        current_prompt=job.prompt,
        status=CollectionStatus.ACTIVE,
        data_origin=origin,
        sort_order=(lowest - 1) if lowest is not None else 0,  # новая коллекция — наверх
    )
    session.add(collection)
    session.flush()
    return collection


def _add_llm_item(session: Session, collection: Collection, media: MediaItem, reason: str) -> None:
    item = CollectionItem(
        collection_id=collection.id,
        media_item_id=media.id,
        sort_order=_next_sort_order(collection),
        relevance_reason=reason,
        added_by=AddedBy.LLM,
        media_item=media,
    )
    session.add(item)
    collection.items.append(item)
    session.flush()


def _remove_accepted(collection: Collection, preview: dict, accepted: list[UUID]) -> int:
    proposed = {r["item_id"] for r in preview["removed"]}
    by_id = {str(i.id): i for i in collection.items}
    count = 0
    for item_id in accepted:
        key = str(item_id)
        if key not in proposed:
            raise AppError(422, "REMOVAL_NOT_PROPOSED", "Это удаление не было предложено")
        item = by_id.get(key)
        if item is None or item.is_pinned:
            continue  # закреплённое автоматически не удаляется
        item.is_excluded = True
        count += 1
    return count
