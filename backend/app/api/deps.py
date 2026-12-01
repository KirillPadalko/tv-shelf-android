import hmac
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
from app.services.images import ImageProxy
from app.services.jobs import JobService
from app.services.suggestions import SuggestionService

INSTALL_ID_RE = re.compile(r"^[A-Za-z0-9_-]{8,64}$")


@dataclass
class Container:
    settings: Settings
    session_factory: sessionmaker[Session]
    catalog: MovieCatalogProvider
    llm: LlmProvider
    jobs: JobService
    images: ImageProxy
    suggestions: SuggestionService


def get_container(request: Request) -> Container:
    return request.app.state.container


ContainerDep = Annotated[Container, Depends(get_container)]


def get_session(container: ContainerDep) -> Iterator[Session]:
    yield from session_scope(container.session_factory)


SessionDep = Annotated[Session, Depends(get_session)]


def require_access_token(
    container: ContainerDep,
    x_access_token: Annotated[str | None, Header()] = None,
) -> None:
    """Если на сервере задан ACCESS_TOKEN, клиент обязан прислать его в X-Access-Token.

    Это защита публичного сервера от случайных обращений и расхода платных вызовов LLM, а не
    полноценная аутентификация: токен зашит в приложение.
    """
    expected = container.settings.access_token.get_secret_value()
    if expected and not (x_access_token and hmac.compare_digest(x_access_token, expected)):
        raise AppError(401, "ACCESS_TOKEN_REQUIRED", "Нужен корректный X-Access-Token")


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
