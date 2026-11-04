import re
from collections.abc import Iterator
from dataclasses import dataclass
from typing import Annotated

from fastapi import Depends, Header, Request
from sqlalchemy.orm import Session, sessionmaker

from app.catalog.base import MovieCatalogProvider
from app.config import Settings
from app.db import session_scope
from app.errors import AppError
from app.llm.base import LlmProvider
from app.models.entities import User
from app.services import collections as collection_service
from app.services.jobs import JobService

INSTALL_ID_RE = re.compile(r"^[A-Za-z0-9_-]{8,64}$")


@dataclass
class Container:
    settings: Settings
    session_factory: sessionmaker[Session]
    catalog: MovieCatalogProvider
    llm: LlmProvider
    jobs: JobService


def get_container(request: Request) -> Container:
    return request.app.state.container


ContainerDep = Annotated[Container, Depends(get_container)]


def get_session(container: ContainerDep) -> Iterator[Session]:
    yield from session_scope(container.session_factory)


SessionDep = Annotated[Session, Depends(get_session)]


def get_current_user(
    session: SessionDep,
    x_install_id: Annotated[str | None, Header()] = None,
) -> User:
    if not x_install_id or not INSTALL_ID_RE.match(x_install_id):
        raise AppError(
            401,
            "INSTALL_ID_REQUIRED",
            "Нужен заголовок X-Install-Id (8–64 символа: буквы, цифры, - _)",
        )
    user = collection_service.get_or_create_user(session, x_install_id)
    session.commit()
    return user


UserDep = Annotated[User, Depends(get_current_user)]
