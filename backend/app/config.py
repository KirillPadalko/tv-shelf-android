from functools import lru_cache
from typing import Literal

from pydantic import Field, SecretStr
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=".env", extra="ignore")

    # Название приложения хранится здесь и отдаётся клиенту через /config.
    app_name: str = "Shelf"
    metadata_language: str = "ru-RU"
    metadata_region: str = "RU"

    database_url: str = "postgresql+psycopg://shelf:shelf@localhost:5432/shelf"

    catalog_provider: Literal["tmdb", "demo"] = "tmdb"
    tmdb_api_key: SecretStr = SecretStr("")
    tmdb_image_base_url: str = "https://image.tmdb.org/t/p/"  # источник картинок для прокси
    # Публичный адрес этого сервера (например, http://1.2.3.4:8001). Если задан, постеры отдаются
    # через /images на этом сервере, а не напрямую с image.tmdb.org (он может быть заблокирован).
    public_base_url: str = ""

    llm_provider: Literal["deepseek", "anthropic", "demo"] = "deepseek"
    llm_api_key: SecretStr = SecretStr("")
    llm_model: str = "deepseek-chat"
    llm_base_url: str = "https://api.deepseek.com"  # для deepseek и других OpenAI-совместимых
    llm_timeout_seconds: float = 90.0
    llm_max_calls: int = Field(default=4, ge=1, le=10)

    max_items: int = Field(default=40, ge=1, le=100)
    generation_rate_limit_per_minute: int = Field(default=6, ge=1)
    # Подсказки к запросу (кнопка «Подсказать уточнения»): отдельный лимит на пользователя.
    suggestion_rate_limit_per_minute: int = Field(default=10, ge=1)

    log_level: str = "INFO"
    log_format: Literal["json", "text"] = "text"

    # Токен доступа к API. Если задан, все /api/v1/* требуют заголовок X-Access-Token.
    access_token: SecretStr = SecretStr("")

    @property
    def effective_llm_provider(self) -> Literal["deepseek", "anthropic", "demo"]:
        if self.llm_provider != "demo" and self.llm_api_key.get_secret_value():
            return self.llm_provider
        return "demo"

    @property
    def effective_catalog_provider(self) -> Literal["tmdb", "unverified", "demo"]:
        if self.catalog_provider == "tmdb" and self.tmdb_api_key.get_secret_value():
            return "tmdb"
        # Реальная LLM без TMDB: произведения принимаются как есть и помечаются непроверенными
        # (без постеров и рейтингов). Это временный режим до подключения TMDB.
        return "unverified" if self.effective_llm_provider != "demo" else "demo"

    @property
    def is_demo(self) -> bool:
        """Демо-режим, если хотя бы один из внешних источников не настроен."""
        return self.effective_catalog_provider != "tmdb" or self.effective_llm_provider == "demo"


@lru_cache
def get_settings() -> Settings:
    return Settings()
