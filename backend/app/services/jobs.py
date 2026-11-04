"""Жизненный цикл задач генерации: создание, фоновый запуск, отмена."""

import logging
from concurrent.futures import ThreadPoolExecutor
from datetime import timedelta
from uuid import UUID

from sqlalchemy import func, select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session, selectinload, sessionmaker

from app.domain.types import DataOrigin, JobStatus, MediaType, Operation
from app.errors import AppError, conflict, not_found
from app.models.entities import Collection, GenerationJob, User, utcnow
from app.schemas.api import GenerationRequest
from app.services import collections as collection_service
from app.services.generation import (
    GenerationParams,
    GenerationPipeline,
    PipelineError,
    PipelineInput,
)
from app.services.preview import build_preview

log = logging.getLogger(__name__)


class JobService:
    def __init__(
        self,
        session_factory: sessionmaker[Session],
        pipeline: GenerationPipeline,
        origin: DataOrigin,
        rate_limit_per_minute: int,
        language: str = "ru",
        executor: ThreadPoolExecutor | None = None,
        run_inline: bool = False,
    ) -> None:
        self._sessions = session_factory
        self._pipeline = pipeline
        self._origin = origin
        self._rate_limit = rate_limit_per_minute
        self._language = language
        self._executor = executor or ThreadPoolExecutor(max_workers=2, thread_name_prefix="gen")
        self._run_inline = run_inline  # в тестах задача выполняется синхронно

    # ------------------------------------------------------------------ create
    def create(
        self,
        session: Session,
        user: User,
        req: GenerationRequest,
        idempotency_key: str | None,
    ) -> tuple[GenerationJob, bool]:
        """Создаёт задачу. Возвращает (job, created); created=False — повтор по ключу."""
        if idempotency_key:
            existing = session.scalar(
                select(GenerationJob).where(
                    GenerationJob.user_id == user.id,
                    GenerationJob.idempotency_key == idempotency_key,
                )
            )
            if existing is not None:
                return existing, False

        self._validate(req)
        self._check_rate(session, user)

        base_version = None
        if req.operation != Operation.CREATE:
            collection = collection_service.get_collection(session, user, req.collection_id)
            base_version = collection.version

        job = GenerationJob(
            user_id=user.id,
            collection_id=req.collection_id if req.operation != Operation.CREATE else None,
            operation=req.operation,
            prompt=req.prompt,
            params={
                "count": req.count,
                "media_types": [m.value for m in req.media_types],
                "year_from": req.year_from,
                "year_to": req.year_to,
                "constraints": req.constraints,
            },
            status=JobStatus.PENDING,
            base_version=base_version,
            idempotency_key=idempotency_key,
        )
        session.add(job)
        try:
            session.flush()
        except IntegrityError as exc:
            session.rollback()
            raise conflict(
                "GENERATION_IN_PROGRESS", "Для этой коллекции уже идёт генерация"
            ) from exc
        return job, True

    @staticmethod
    def _validate(req: GenerationRequest) -> None:
        if req.operation == Operation.CREATE:
            if req.collection_id is not None:
                raise AppError(422, "VALIDATION_ERROR", "collection_id не нужен для create")
            if len(req.prompt) < 3:
                raise AppError(422, "VALIDATION_ERROR", "Опишите, что хотите посмотреть")
        else:
            if req.collection_id is None:
                raise AppError(422, "VALIDATION_ERROR", "Нужен collection_id")
            if req.operation == Operation.REFINE and not req.prompt:
                raise AppError(422, "VALIDATION_ERROR", "Укажите, что уточнить")
        if req.year_from and req.year_to and req.year_from > req.year_to:
            raise AppError(422, "VALIDATION_ERROR", "year_from больше year_to")

    def _check_rate(self, session: Session, user: User) -> None:
        since = utcnow() - timedelta(minutes=1)
        recent = session.scalar(
            select(func.count())
            .select_from(GenerationJob)
            .where(GenerationJob.user_id == user.id, GenerationJob.created_at >= since)
        )
        if recent >= self._rate_limit:
            raise AppError(
                429, "RATE_LIMITED", "Слишком много запросов генерации, подождите минуту"
            )

    # --------------------------------------------------------------------- run
    def start(self, job_id: UUID) -> None:
        if self._run_inline:
            self.run(job_id)
        else:
            self._executor.submit(self._safe_run, job_id)

    def _safe_run(self, job_id: UUID) -> None:
        try:
            self.run(job_id)
        except Exception:  # noqa: BLE001 - фоновый поток не должен падать молча
            log.exception("generation job %s crashed", job_id)
            self._fail(job_id, "INTERNAL_ERROR", "Внутренняя ошибка генерации")

    def run(self, job_id: UUID) -> None:
        with self._sessions() as session:
            job = session.get(GenerationJob, job_id)
            if job is None or job.status != JobStatus.PENDING:
                return
            inp = self._build_input(session, job)
            job.status = JobStatus.RUNNING
            session.commit()

        try:
            output = self._pipeline.run(inp)
        except PipelineError as exc:
            log.info("job %s failed: %s", job_id, exc.code)
            self._fail(job_id, exc.code, exc.message)
            return

        with self._sessions() as session:
            job = session.get(GenerationJob, job_id)
            if job is None or job.status != JobStatus.RUNNING:
                return  # отменена, пока шла генерация
            job.preview = build_preview(job.operation, output, self._origin)
            job.status = JobStatus.READY
            session.commit()

    def _build_input(self, session: Session, job: GenerationJob) -> PipelineInput:
        p = job.params
        params = GenerationParams(
            count=p.get("count"),
            media_types=tuple(MediaType(m) for m in p.get("media_types", [])),
            year_from=p.get("year_from"),
            year_to=p.get("year_to"),
            constraints=p.get("constraints"),
        )
        if job.operation == Operation.CREATE:
            return PipelineInput(Operation.CREATE, job.prompt, params, language=self._language)
        collection = session.scalar(
            select(Collection)
            .where(Collection.id == job.collection_id)
            .options(selectinload(Collection.items))
        )
        return PipelineInput(
            operation=job.operation,
            prompt=collection.current_prompt,
            params=params,
            instruction=job.prompt or None,
            current=tuple(collection_service.item_states(collection)),
            language=self._language,
        )

    def _fail(self, job_id: UUID, code: str, message: str) -> None:
        with self._sessions() as session:
            job = session.get(GenerationJob, job_id)
            if job is None or job.status in (JobStatus.CANCELLED, JobStatus.APPLIED):
                return
            job.status = JobStatus.FAILED
            job.error_code = code
            job.error_message = message
            session.commit()

    # ------------------------------------------------------------------ lookup
    @staticmethod
    def get(session: Session, user: User, job_id: UUID) -> GenerationJob:
        job = session.scalar(
            select(GenerationJob).where(
                GenerationJob.id == job_id, GenerationJob.user_id == user.id
            )
        )
        if job is None:
            raise not_found("Задача генерации")
        return job

    @staticmethod
    def cancel(session: Session, job: GenerationJob) -> GenerationJob:
        if job.status not in (JobStatus.PENDING, JobStatus.RUNNING, JobStatus.READY):
            raise conflict("JOB_FINISHED", f"Задача уже в статусе {job.status.value}")
        job.status = JobStatus.CANCELLED
        session.flush()
        return job

    @staticmethod
    def recover_stuck(session: Session) -> int:
        """При старте сервера задачи в PENDING/RUNNING больше не выполняются."""
        stuck = session.scalars(
            select(GenerationJob).where(
                GenerationJob.status.in_([JobStatus.PENDING, JobStatus.RUNNING])
            )
        ).all()
        for job in stuck:
            job.status = JobStatus.FAILED
            job.error_code = "SERVER_RESTARTED"
            job.error_message = "Сервер был перезапущен во время генерации"
        return len(stuck)
