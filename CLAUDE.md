# Shelf — персональная кинополка для Android TV

Пользователь описывает, что хочет посмотреть → LLM предлагает подборку → каталог (TMDB) подтверждает существование и даёт метаданные → подборка сохраняется как редактируемая коллекция. Подробности: `docs/architecture.md`, `docs/data-model.md`, `docs/llm-pipeline.md`, `docs/implementation-plan.md`.

## Структура
- `backend/` — FastAPI, SQLAlchemy 2 (sync), Alembic, PostgreSQL. Python 3.12, менеджер `uv`.
- `android/` — Kotlin, Compose for TV, Room, Retrofit. Gradle Kotlin DSL.
- Название приложения: `APP_NAME` (backend, `app/config.py`) и `app_name` (Android `strings.xml`).

## Правила (не нарушать)
- Ключи API только на сервере и в `.env` (не коммитить). Ничего секретного в клиенте, логах и ответах API.
- LLM не источник фактов: рейтинги, постеры, id каталога — только из каталога. Ответ LLM проходит Pydantic-контракт (`schemas/llm_contract.py`): лишние поля отбрасываются, а не сохраняются.
- Ручные правки пользователя (закрепление, исключение, статусы, порядок) не теряются при генерации. Удаление существующих элементов только предлагается и применяется после подтверждения (`accepted_removals`). Логика — `domain/merge.py`.
- Демо-данные (`source="demo"`, `verified=false`) не смешиваются с реальными и всегда помечены в UI.
- Бизнес-логика не в HTTP-обработчиках и не в Composable. Промпты только в `app/llm/prompts.py`.
- Не заявлять, что тест прошёл, если он не запускался. Не делать фиктивных эндпоинтов и интеграций.
- Не добавлять видеоплеер, оплату, рекламу, интеграции со стримингами.

## Backend: команды (из `backend/`)
```bash
export PATH=$HOME/.local/bin:$PATH          # uv и python3.12
uv sync                                     # зависимости
uv run python scripts/dev_db.py             # PostgreSQL без Docker; печатает DATABASE_URL (оставить работать)
export DATABASE_URL='<строка из dev_db.py>'
uv run alembic upgrade head                 # миграции
uv run uvicorn app.main:app_factory --factory --reload   # API на :8000, OpenAPI на /docs
uv run pytest                               # тесты (поднимают собственный PostgreSQL через pgserver)
uv run ruff check . && uv run ruff format . # линтер и форматирование
uv run alembic revision --autogenerate -m "..."  # новая миграция (проверять вручную)
```
Без `TMDB_API_KEY` / `LLM_API_KEY` backend работает в демо-режиме.

## Android: команды (из `android/`)
Gradle запускать **без** прокси-переменных окружения (локальный прокси ломает TLS к Google Maven):
```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
export ANDROID_HOME=$HOME/Library/Android/sdk
export PATH=$HOME/.local/bin:$ANDROID_HOME/platform-tools:$PATH
env -u HTTP_PROXY -u HTTPS_PROXY -u http_proxy -u https_proxy ./gradlew assembleDebug
env -u HTTP_PROXY -u HTTPS_PROXY -u http_proxy -u https_proxy ./gradlew testDebugUnitTest
env -u HTTP_PROXY -u HTTPS_PROXY -u http_proxy -u https_proxy ./gradlew connectedDebugAndroidTest   # UI-тесты пультом (эмулятор запущен)
android emulator start tv_api36             # эмулятор Android TV (API 36, ARM64)
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
Эмулятор достаёт backend на машине по `http://10.0.2.2:8000`.

## Android: дизайн
Тёмная палитра с единственным лавандовым акцентом (`ShelfColors`), общий фон `ShelfBackground`, карточки через `FocusableCard` (масштаб 1.04, свечение, затемнение неактивных), главные действия — светлые «таблетки», остальное в меню «⋮». Постеры: `PosterImage`/`BackdropImage` с градиентной заглушкой по названию. Никаких фильтров, сортировки и статусов в UI; «Смотреть» запускает внешний плеер (системный `ACTION_VIEW`) по адресу стрима домашнего сервера (`docs/home-server-api.md`); встроенного плеера нет.

## Android: заметки
- Экран эмулятора 1920×1080 при 320 dpi = 960×540 dp; текст не мельче 14sp, поля безопасной зоны 48 dp.
- Фокус: ShelfSurface (рамка + масштаб), восстановление фокуса по id после возврата; поле ввода открывает клавиатуру только по OK (`ShelfTextField`).
- Тестовые фейки (`FakeRepository`) лежат в `app/src/sharedTest` и используются и JVM-, и instrumented-тестами.
- Версии: AGP 9.1.0, Gradle 9.3.1, Kotlin 2.3.20, Room 2.8.5 (KSP 2.3.13), tv-material 1.1.0.

## Тесты и честность отчётов
Backend: pytest на настоящем PostgreSQL. Адаптеры TMDB/LLM проверены на сконструированных ответах (`httpx.MockTransport`), не на живом API. Docker-compose написан, но на этой машине Docker нет — не запускался.
