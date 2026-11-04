from collections.abc import Iterator

from sqlalchemy import Engine, create_engine
from sqlalchemy.orm import Session, sessionmaker


def make_engine(database_url: str) -> Engine:
    return create_engine(database_url, pool_pre_ping=True)


def make_session_factory(engine: Engine) -> sessionmaker[Session]:
    return sessionmaker(engine, expire_on_commit=False)


def session_scope(factory: sessionmaker[Session]) -> Iterator[Session]:
    """Сессия на запрос. Commit делает обработчик явно, до формирования ответа:
    иначе клиент может получить ответ раньше, чем изменения станут видны другим запросам.
    Незакоммиченное откатывается при закрытии."""
    session = factory()
    try:
        yield session
    finally:
        session.close()
