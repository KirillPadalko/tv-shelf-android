import uuid
from datetime import UTC, datetime
from typing import Any

from sqlalchemy import (
    Boolean,
    DateTime,
    Enum,
    Float,
    ForeignKey,
    Index,
    Integer,
    MetaData,
    String,
    Text,
    UniqueConstraint,
    text,
)
from sqlalchemy.dialects.postgresql import JSONB
from sqlalchemy.orm import DeclarativeBase, Mapped, mapped_column, relationship

from app.domain.types import (
    AddedBy,
    CollectionStatus,
    DataOrigin,
    JobStatus,
    MediaType,
    Operation,
    Reliability,
    RevisionOp,
    WatchStatus,
)


def utcnow() -> datetime:
    return datetime.now(UTC)


def str_enum(enum_cls: type) -> Enum:
    """VARCHAR вместо нативного PG enum (проще миграции).

    CHECK на уровне БД не создаётся: SQLAlchemy именует его по типу, и один тип
    в двух колонках одной таблицы даёт конфликт. Допустимые значения гарантируют
    Enum в ORM и Pydantic-схемы.
    """
    return Enum(
        enum_cls,
        native_enum=False,
        length=24,
        values_callable=lambda e: [m.value for m in e],
        create_constraint=False,
    )


class Base(DeclarativeBase):
    metadata = MetaData(
        naming_convention={
            "ix": "ix_%(column_0_label)s",
            "uq": "uq_%(table_name)s_%(column_0_name)s",
            "ck": "ck_%(table_name)s_%(column_0_name)s",
            "fk": "fk_%(table_name)s_%(column_0_name)s_%(referred_table_name)s",
            "pk": "pk_%(table_name)s",
        }
    )


class User(Base):
    __tablename__ = "users"

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=uuid.uuid4)
    install_id: Mapped[str] = mapped_column(String(64), unique=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)


class Collection(Base):
    __tablename__ = "collections"

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=uuid.uuid4)
    user_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"))
    title: Mapped[str] = mapped_column(String(200))
    description: Mapped[str] = mapped_column(Text, default="")
    original_prompt: Mapped[str] = mapped_column(Text)
    current_prompt: Mapped[str] = mapped_column(Text)
    status: Mapped[CollectionStatus] = mapped_column(
        str_enum(CollectionStatus), default=CollectionStatus.ACTIVE
    )
    data_origin: Mapped[DataOrigin] = mapped_column(str_enum(DataOrigin))
    sort_order: Mapped[int] = mapped_column(Integer, default=0)
    is_pinned: Mapped[bool] = mapped_column(Boolean, default=False)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), default=utcnow, onupdate=utcnow
    )
    version: Mapped[int] = mapped_column(Integer, default=1)
    deleted_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)

    items: Mapped[list["CollectionItem"]] = relationship(
        back_populates="collection",
        cascade="all, delete-orphan",
        order_by="CollectionItem.sort_order",
    )

    __table_args__ = (
        Index("ix_collections_showcase", "user_id", "is_pinned", "sort_order", "created_at"),
    )


class MediaItem(Base):
    __tablename__ = "media_items"

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=uuid.uuid4)
    source: Mapped[str] = mapped_column(String(16))
    source_id: Mapped[str] = mapped_column(String(64))
    media_type: Mapped[MediaType] = mapped_column(str_enum(MediaType))
    title: Mapped[str] = mapped_column(String(300))
    original_title: Mapped[str | None] = mapped_column(String(300), nullable=True)
    release_year: Mapped[int | None] = mapped_column(Integer, nullable=True)
    overview: Mapped[str | None] = mapped_column(Text, nullable=True)
    poster_path: Mapped[str | None] = mapped_column(String(300), nullable=True)
    backdrop_path: Mapped[str | None] = mapped_column(String(300), nullable=True)
    genres: Mapped[list[str]] = mapped_column(JSONB, default=list)
    runtime: Mapped[int | None] = mapped_column(Integer, nullable=True)
    countries: Mapped[list[str]] = mapped_column(JSONB, default=list)
    external_ids: Mapped[dict[str, Any]] = mapped_column(JSONB, default=dict)
    verified: Mapped[bool] = mapped_column(Boolean, default=False)
    metadata_updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)

    ratings: Mapped[list["Rating"]] = relationship(
        back_populates="media_item", cascade="all, delete-orphan"
    )

    __table_args__ = (UniqueConstraint("source", "source_id", name="uq_media_source"),)


class Rating(Base):
    __tablename__ = "ratings"

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=uuid.uuid4)
    media_item_id: Mapped[uuid.UUID] = mapped_column(
        ForeignKey("media_items.id", ondelete="CASCADE")
    )
    source: Mapped[str] = mapped_column(String(24))
    value: Mapped[float] = mapped_column(Float)
    scale_max: Mapped[float] = mapped_column(Float)
    votes: Mapped[int | None] = mapped_column(Integer, nullable=True)
    fetched_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)
    reliability: Mapped[Reliability] = mapped_column(
        str_enum(Reliability), default=Reliability.CONFIRMED
    )

    media_item: Mapped[MediaItem] = relationship(back_populates="ratings")

    __table_args__ = (UniqueConstraint("media_item_id", "source", name="uq_rating_source"),)


class CollectionItem(Base):
    __tablename__ = "collection_items"

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=uuid.uuid4)
    collection_id: Mapped[uuid.UUID] = mapped_column(
        ForeignKey("collections.id", ondelete="CASCADE")
    )
    media_item_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("media_items.id"))
    sort_order: Mapped[int] = mapped_column(Integer, default=0)
    watch_status: Mapped[WatchStatus] = mapped_column(
        str_enum(WatchStatus), default=WatchStatus.UNWATCHED
    )
    is_pinned: Mapped[bool] = mapped_column(Boolean, default=False)
    is_excluded: Mapped[bool] = mapped_column(Boolean, default=False)
    relevance_reason: Mapped[str | None] = mapped_column(Text, nullable=True)
    added_by: Mapped[AddedBy] = mapped_column(str_enum(AddedBy), default=AddedBy.LLM)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), default=utcnow, onupdate=utcnow
    )

    collection: Mapped[Collection] = relationship(back_populates="items")
    media_item: Mapped[MediaItem] = relationship(lazy="joined")

    __table_args__ = (
        Index("ix_collection_items_order", "collection_id", "sort_order"),
        # Одна строка на пару (коллекция, произведение): дублей нет, а исключённое
        # произведение возвращается переключением is_excluded, а не новой строкой.
        UniqueConstraint("collection_id", "media_item_id", name="uq_collection_item_pair"),
    )


class WatchStatusEvent(Base):
    __tablename__ = "watch_status_events"

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=uuid.uuid4)
    collection_item_id: Mapped[uuid.UUID] = mapped_column(
        ForeignKey("collection_items.id", ondelete="CASCADE")
    )
    from_status: Mapped[WatchStatus] = mapped_column(str_enum(WatchStatus))
    to_status: Mapped[WatchStatus] = mapped_column(str_enum(WatchStatus))
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)


class CollectionRevision(Base):
    __tablename__ = "collection_revisions"

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=uuid.uuid4)
    collection_id: Mapped[uuid.UUID] = mapped_column(
        ForeignKey("collections.id", ondelete="CASCADE")
    )
    revision_number: Mapped[int] = mapped_column(Integer)
    operation: Mapped[RevisionOp] = mapped_column(str_enum(RevisionOp))
    prompt: Mapped[str | None] = mapped_column(Text, nullable=True)
    changes: Mapped[dict[str, Any]] = mapped_column(JSONB, default=dict)
    snapshot: Mapped[dict[str, Any]] = mapped_column(JSONB, default=dict)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)

    __table_args__ = (
        UniqueConstraint("collection_id", "revision_number", name="uq_revision_number"),
    )


class GenerationJob(Base):
    __tablename__ = "generation_jobs"

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=uuid.uuid4)
    user_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"))
    collection_id: Mapped[uuid.UUID | None] = mapped_column(
        ForeignKey("collections.id", ondelete="CASCADE"), nullable=True
    )
    operation: Mapped[Operation] = mapped_column(str_enum(Operation))
    prompt: Mapped[str] = mapped_column(Text)
    params: Mapped[dict[str, Any]] = mapped_column(JSONB, default=dict)
    status: Mapped[JobStatus] = mapped_column(str_enum(JobStatus), default=JobStatus.PENDING)
    preview: Mapped[dict[str, Any] | None] = mapped_column(JSONB, nullable=True)
    error_code: Mapped[str | None] = mapped_column(String(48), nullable=True)
    error_message: Mapped[str | None] = mapped_column(Text, nullable=True)
    base_version: Mapped[int | None] = mapped_column(Integer, nullable=True)
    idempotency_key: Mapped[str | None] = mapped_column(String(80), nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), default=utcnow, onupdate=utcnow
    )

    __table_args__ = (
        Index(
            "uq_job_idempotency",
            "user_id",
            "idempotency_key",
            unique=True,
            postgresql_where=text("idempotency_key IS NOT NULL"),
        ),
        Index(
            "uq_job_active_per_collection",
            "collection_id",
            unique=True,
            postgresql_where=text("status IN ('PENDING','RUNNING') AND collection_id IS NOT NULL"),
        ),
    )
