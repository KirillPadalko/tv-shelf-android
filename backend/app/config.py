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
    tmdb_image_base_url: str = "https://image.tmdb.org/t/p/"

    llm_provider: Literal["anthropic", "demo"] = "anthropic"
    llm_api_key: SecretStr = SecretStr("")
    llm_model: str = "claude-sonnet-5-5"
    llm_timeout_seconds: float = 60.0
    llm_max_calls: int = Field(default=4, ge=1, le=10)

    max_items: int = Field(default=40, ge=1, le=100)
    generation_rate_limit_per_minute: int = Field(default=6, ge=1)

    log_level: str = "INFO"
    log_format: Literal["json", "text"] = "text"

    @property
    def effective_catalog_provider(self) -> Literal["tmdb", "demo"]:
        if self.catalog_provider == "tmdb" and self.tmdb_api_key.get_secret_value():
            return "tmdb"
        return "demo"

    @property
    def effective_llm_provider(self) -> Literal["anthropic", "demo"]:
        if self.llm_provider == "anthropic" and self.llm_api_key.get_secret_value():
            return "anthropic"
        return "demo"

    @property
    def is_demo(self) -> bool:
        """Демо-режим, если хотя бы один из внешних источников не настроен."""
        return "demo" in (self.effective_catalog_provider, self.effective_llm_provider)


@lru_cache
def get_settings() -> Settings:
    return Settings()
