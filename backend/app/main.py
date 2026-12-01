import logging
from contextlib import asynccontextmanager

from fastapi import APIRouter, Depends, FastAPI
from sqlalchemy import text
from sqlalchemy.orm import Session, sessionmaker

from app.api import collections, generations, images, suggestions
from app.api.deps import Container, ContainerDep, require_access_token
from app.catalog.base import MovieCatalogProvider
from app.catalog.demo import DemoCatalogProvider
from app.config import Settings, get_settings
from app.db import make_engine, make_session_factory
from app.domain.types import DataOrigin
from app.errors import install_error_handlers
from app.llm.base import LlmProvider
from app.llm.demo import DemoLlmProvider
from app.logging_setup import configure_logging
from app.schemas.api import ConfigOut, HealthOut
from app.services.generation import GenerationPipeline
from app.services.images import ImageProxy
from app.services.jobs import JobService
from app.services.suggestions import SuggestionService

log = logging.getLogger(__name__)


def build_catalog(settings: Settings) -> MovieCatalogProvider:
    if settings.effective_catalog_provider == "tmdb":
        from app.catalog.tmdb import TmdbCatalogProvider

        public = settings.public_base_url.rstrip("/")
        return TmdbCatalogProvider(
            api_key=settings.tmdb_api_key.get_secret_value(),
            language=settings.metadata_language,
            # Картинки через наш /images (если известен публичный адрес), иначе напрямую с TMDB.
            image_base_url=f"{public}/images/" if public else settings.tmdb_image_base_url,
        )
    if settings.effective_catalog_provider == "unverified":
        from app.catalog.unverified import UnverifiedCatalogProvider

        return UnverifiedCatalogProvider()
    return DemoCatalogProvider()


def build_llm(settings: Settings) -> LlmProvider:
    if settings.effective_llm_provider == "deepseek":
        from app.llm.openai_compat import OpenAiCompatibleLlmProvider

        return OpenAiCompatibleLlmProvider(
            name="deepseek",
            base_url=settings.llm_base_url,
            api_key=settings.llm_api_key.get_secret_value(),
            model=settings.llm_model,
            timeout=settings.llm_timeout_seconds,
        )
    if settings.effective_llm_provider == "anthropic":
        from app.llm.anthropic import AnthropicLlmProvider

        return AnthropicLlmProvider(
            api_key=settings.llm_api_key.get_secret_value(),
            model=settings.llm_model,
            timeout=settings.llm_timeout_seconds,
        )
    return DemoLlmProvider()


def build_container(
    settings: Settings,
    session_factory: sessionmaker[Session] | None = None,
    catalog: MovieCatalogProvider | None = None,
    llm: LlmProvider | None = None,
    run_jobs_inline: bool = False,
) -> Container:
    session_factory = session_factory or make_session_factory(make_engine(settings.database_url))
    catalog = catalog or build_catalog(settings)
    llm = llm or build_llm(settings)
    pipeline = GenerationPipeline(
        llm, catalog, max_calls=settings.llm_max_calls, max_items=settings.max_items
    )
    origin = DataOrigin.DEMO if (catalog.is_demo or llm.is_demo) else DataOrigin.REAL
    jobs = JobService(
        session_factory,
        pipeline,
        origin,
        settings.generation_rate_limit_per_minute,
        language=settings.metadata_language.split("-")[0],
        run_inline=run_jobs_inline,
    )
    images = ImageProxy(settings.tmdb_image_base_url)
    suggestions = SuggestionService(
        llm,
        settings.suggestion_rate_limit_per_minute,
        language=settings.metadata_language.split("-")[0],
    )
    return Container(settings, session_factory, catalog, llm, jobs, images, suggestions)


def create_app(container: Container | None = None) -> FastAPI:
    settings = container.settings if container else get_settings()
    configure_logging(settings)
    container = container or build_container(settings)

    @asynccontextmanager
    async def lifespan(_: FastAPI):
        with container.session_factory() as session:
            stuck = JobService.recover_stuck(session)
            session.commit()
        if stuck:
            log.warning("marked %d interrupted generation jobs as failed", stuck)
        log.info(
            "%s started (catalog=%s, llm=%s, demo=%s)",
            settings.app_name,
            container.catalog.name,
            container.llm.name,
            container.catalog.is_demo or container.llm.is_demo,
        )
        yield

    app = FastAPI(title=f"{settings.app_name} API", version="0.1.0", lifespan=lifespan)
    app.state.container = container
    install_error_handlers(app)

    @app.get("/health", response_model=HealthOut, tags=["system"])
    def health(c: ContainerDep) -> HealthOut:
        with c.session_factory() as session:
            session.execute(text("select 1"))
        return HealthOut(
            status="ok",
            app_name=c.settings.app_name,
            is_demo=c.catalog.is_demo or c.llm.is_demo,
        )

    api = APIRouter(prefix="/api/v1", dependencies=[Depends(require_access_token)])

    @api.get("/config", response_model=ConfigOut, tags=["system"])
    def config(c: ContainerDep) -> ConfigOut:
        return ConfigOut(
            app_name=c.settings.app_name,
            is_demo=c.catalog.is_demo or c.llm.is_demo,
            llm_provider=c.llm.name,
            catalog_provider=c.catalog.name,
            max_items=c.settings.max_items,
            metadata_language=c.settings.metadata_language,
        )

    api.include_router(collections.router)
    api.include_router(generations.router)
    api.include_router(suggestions.router)
    app.include_router(images.router)
    app.include_router(api)
    return app


def app_factory() -> FastAPI:
    """Точка входа для uvicorn: `uvicorn app.main:app_factory --factory`."""
    return create_app()
