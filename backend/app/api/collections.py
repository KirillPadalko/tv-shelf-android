from typing import Annotated
from uuid import UUID

from fastapi import APIRouter, Header, Query, Response, status
from sqlalchemy import select

from app.api.deps import ContainerDep, SessionDep, UserDep
from app.api.presenters import detail_out, item_out, media_out, summary_out
from app.domain.types import WatchStatus
from app.errors import AppError, not_found
from app.models.entities import MediaItem
from app.schemas.api import (
    AddItemBody,
    CollectionDetail,
    CollectionItemOut,
    CollectionPatch,
    CollectionSummary,
    ItemPatch,
    MediaItemOut,
    Page,
    ReorderBody,
    RevisionOut,
)
from app.services import collections as svc

router = APIRouter(tags=["collections"])


@router.get("/collections", response_model=Page[CollectionSummary])
def list_collections(
    c: ContainerDep,
    session: SessionDep,
    user: UserDep,
    limit: Annotated[int, Query(ge=1, le=100)] = 50,
    cursor: str | None = None,
):
    rows, next_cursor = svc.list_collections(session, user, limit, cursor)
    return Page[CollectionSummary](
        items=[summary_out(r, c.catalog) for r in rows], next_cursor=next_cursor
    )


@router.post("/collections/reorder", status_code=status.HTTP_204_NO_CONTENT)
def reorder_collections(body: ReorderBody, session: SessionDep, user: UserDep) -> Response:
    svc.reorder_collections(session, user, body.ids)
    session.commit()
    return Response(status_code=204)


@router.get("/collections/{collection_id}", response_model=CollectionDetail)
def get_collection(
    collection_id: UUID,
    c: ContainerDep,
    session: SessionDep,
    user: UserDep,
    watch_status: Annotated[WatchStatus | None, Query(alias="status")] = None,
    include_excluded: bool = False,
):
    collection = svc.get_collection(session, user, collection_id)
    return detail_out(collection, c.catalog, watch_status, include_excluded)


@router.patch("/collections/{collection_id}", response_model=CollectionDetail)
def patch_collection(
    collection_id: UUID,
    body: CollectionPatch,
    c: ContainerDep,
    session: SessionDep,
    user: UserDep,
    if_match: Annotated[int | None, Header()] = None,
):
    collection = svc.get_collection(session, user, collection_id, lock=True)
    svc.patch_collection(session, collection, body, if_match)
    session.commit()
    return detail_out(collection, c.catalog)


@router.delete("/collections/{collection_id}", status_code=status.HTTP_204_NO_CONTENT)
def delete_collection(collection_id: UUID, session: SessionDep, user: UserDep) -> Response:
    collection = svc.get_collection(session, user, collection_id)
    svc.soft_delete(session, collection)
    session.commit()
    return Response(status_code=204)


@router.post(
    "/collections/{collection_id}/items",
    response_model=CollectionItemOut,
    status_code=status.HTTP_201_CREATED,
)
def add_item(
    collection_id: UUID, body: AddItemBody, c: ContainerDep, session: SessionDep, user: UserDep
):
    collection = svc.get_collection(session, user, collection_id, lock=True)
    item = svc.add_manual_item(session, collection, body.media_item_id)
    session.commit()
    return item_out(item, c.catalog)


@router.post("/collections/{collection_id}/items/reorder", status_code=status.HTTP_204_NO_CONTENT)
def reorder_items(
    collection_id: UUID, body: ReorderBody, session: SessionDep, user: UserDep
) -> Response:
    collection = svc.get_collection(session, user, collection_id, lock=True)
    svc.reorder_items(session, collection, body.ids)
    session.commit()
    return Response(status_code=204)


@router.patch("/collections/{collection_id}/items/{item_id}", response_model=CollectionItemOut)
def patch_item(
    collection_id: UUID,
    item_id: UUID,
    body: ItemPatch,
    c: ContainerDep,
    session: SessionDep,
    user: UserDep,
):
    collection = svc.get_collection(session, user, collection_id, lock=True)
    item = svc.get_item(session, collection, item_id)
    svc.update_item(session, collection, item, body)
    session.commit()
    return item_out(item, c.catalog)


@router.delete(
    "/collections/{collection_id}/items/{item_id}", status_code=status.HTTP_204_NO_CONTENT
)
def exclude_item(
    collection_id: UUID, item_id: UUID, session: SessionDep, user: UserDep
) -> Response:
    """Исключает произведение из коллекции (строка остаётся для истории)."""
    collection = svc.get_collection(session, user, collection_id, lock=True)
    item = svc.get_item(session, collection, item_id)
    svc.update_item(session, collection, item, ItemPatch(is_excluded=True))
    session.commit()
    return Response(status_code=204)


@router.get("/collections/{collection_id}/revisions", response_model=list[RevisionOut])
def list_revisions(collection_id: UUID, session: SessionDep, user: UserDep):
    collection = svc.get_collection(session, user, collection_id)
    return svc.list_revisions(session, collection)


@router.post(
    "/collections/{collection_id}/revisions/{revision_id}/restore", response_model=CollectionDetail
)
def restore_revision(
    collection_id: UUID,
    revision_id: UUID,
    c: ContainerDep,
    session: SessionDep,
    user: UserDep,
):
    collection = svc.get_collection(session, user, collection_id, lock=True)
    svc.restore_revision(session, collection, revision_id)
    session.commit()
    return detail_out(collection, c.catalog)


@router.get("/media/{media_id}", response_model=MediaItemOut)
def get_media(media_id: UUID, c: ContainerDep, session: SessionDep, user: UserDep):
    media = session.scalar(select(MediaItem).where(MediaItem.id == media_id))
    if media is None:
        raise not_found("Произведение")
    return media_out(media, c.catalog)


__all__ = ["router", "AppError"]
