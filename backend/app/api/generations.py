from typing import Annotated
from uuid import UUID

from fastapi import APIRouter, Header, Response, status

from app.api.deps import ContainerDep, SessionDep, UserDep
from app.api.presenters import detail_out
from app.catalog.base import MovieCatalogProvider
from app.schemas.api import ApplyBody, CollectionDetail, GenerationOut, GenerationRequest
from app.services import collections as collection_service
from app.services.jobs import JobService

router = APIRouter(prefix="/generations", tags=["generations"])


def _with_image_urls(preview: dict | None, catalog: MovieCatalogProvider) -> dict | None:
    """В предпросмотре хранятся относительные пути; полный URL строится при выдаче."""
    if preview is None:
        return None
    enriched = dict(preview)
    enriched["added"] = []
    for added in preview.get("added", []):
        entry = dict(added["entry"])
        own = entry["source"] == catalog.name
        entry["poster_url"] = catalog.image_url(entry.get("poster_path"), "poster") if own else None
        enriched["added"].append({**added, "entry": entry})
    return enriched


def _out(job, catalog: MovieCatalogProvider) -> GenerationOut:
    return GenerationOut(
        id=job.id,
        status=job.status,
        operation=job.operation,
        collection_id=job.collection_id,
        error_code=job.error_code,
        error_message=job.error_message,
        preview=_with_image_urls(job.preview, catalog),
        created_at=job.created_at,
        updated_at=job.updated_at,
    )


@router.post("", response_model=GenerationOut, status_code=status.HTTP_202_ACCEPTED)
def start_generation(
    body: GenerationRequest,
    response: Response,
    c: ContainerDep,
    session: SessionDep,
    user: UserDep,
    idempotency_key: Annotated[str | None, Header(max_length=80)] = None,
):
    job, created = c.jobs.create(session, user, body, idempotency_key)
    session.commit()
    if created:
        c.jobs.start(job.id)
    else:
        response.status_code = status.HTTP_200_OK  # повтор по тому же ключу
    session.refresh(job)
    return _out(job, c.catalog)


@router.get("/{job_id}", response_model=GenerationOut)
def get_generation(job_id: UUID, c: ContainerDep, session: SessionDep, user: UserDep):
    return _out(JobService.get(session, user, job_id), c.catalog)


@router.post("/{job_id}/apply", response_model=CollectionDetail)
def apply_generation(
    job_id: UUID,
    body: ApplyBody,
    c: ContainerDep,
    session: SessionDep,
    user: UserDep,
):
    job = JobService.get(session, user, job_id)
    collection = collection_service.apply_generation(session, user, job, body)
    session.commit()
    return detail_out(collection, c.catalog)


@router.post("/{job_id}/cancel", response_model=GenerationOut)
def cancel_generation(job_id: UUID, c: ContainerDep, session: SessionDep, user: UserDep):
    job = JobService.cancel(session, JobService.get(session, user, job_id))
    session.commit()
    return _out(job, c.catalog)
