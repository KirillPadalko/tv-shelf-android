# План реализации и контракт API

## Риски и решения, требующие внимания

| # | Риск | Решение / статус |
|---|---|---|
| 1 | Нет Docker на машине разработки | `docker-compose.yml` написан, но **не запускался**. Локально backend и тесты идут на PostgreSQL 16 из `pgserver` (dev-зависимость, `scripts/dev_db.py`). |
| 2 | Нет ключей TMDB и LLM | Автоматический demo-режим; реальные адаптеры реализованы, но **не проверены на живых API** до появления ключей. Юнит-тесты проверяют их разбор ответов на записанных/сконструированных фикстурах, это не заменяет интеграционную проверку. |
| 3 | Лицензия на рейтинги | IMDb, Кинопоиск, Rotten Tomatoes: не подключены — нет проверенного легального API, пригодного для MVP. Подключается через `RatingProvider`. Единственный рейтинг в MVP — TMDB `vote_average` (при настроенном TMDB), с указанием источника. UI скрывает отсутствующие. |
| 4 | Галлюцинации LLM | Кандидат принимается только после подтверждения каталогом; год и тип берутся из каталога. |
| 5 | Совместимость AGP 9 / Kotlin / KSP / Room | Версии фиксируются после проверки сборки; при проблемах Room-кодген — KSP или `kapt`, решение в `android/README`. |
| 6 | Compose for TV (`androidx.tv`) — альфа/бета API | Используются только стабильные части `tv-material`; остальное — обычный Compose с собственной обработкой фокуса. |
| 7 | Экранная клавиатура на TV неудобна | Используется системное поле ввода; архитектура ввода изолирована в `QueryInput`, голос добавляется позднее. |
| 8 | Прокси в окружении разработчика ломает Gradle | Запускать Gradle с `env -u HTTP_PROXY -u HTTPS_PROXY ...`; задокументировано в CLAUDE.md. |
| 9 | minSdk / версии | **minSdk 26** (Android 8.0): покрывает основную массу ТВ-приставок, `tv-material` требует ≥ 21. Транзитивно подтянулся Compose UI 1.12, которому нужен AGP ≥ 9.1.0 → AGP 9.1.0, Gradle 9.3.1. Проверено сборкой и тестами. |
| 10 | Фокус и прокрутка на ТВ | Compose на ТВ по умолчанию удерживает сфокусированную строку на 30% высоты и уводит шапку; экран коллекции задаёт минимальную прокрутку (`BringIntoViewSpec`). Экран 1920×1080 при 320 dpi = 960×540 dp: размеры подбирались под него. |

## Структура репозитория

```
tv-shelf/
  CLAUDE.md  README.md  .env.example  docker-compose.yml
  docs/
  backend/   (FastAPI, Alembic, tests)
  android/   (Gradle Kotlin DSL, модуль app)
```

## Контракт REST API (v1, префикс `/api/v1`, OpenAPI на `/docs`)

Заголовки: `X-Install-Id` (обязателен для всех, кроме `/health`, `/config`), `Idempotency-Key` (необязателен, для `POST /generations` и `apply`).

Единый формат ошибки: `{"error": {"code": "STRING", "message": "…", "details": {…}}}`.

| Метод | Путь | Назначение |
|---|---|---|
| GET | `/health` | liveness, режимы demo/real, версия |
| GET | `/config` | `app_name`, режимы, лимиты, базовые URL изображений |
| GET | `/collections` | список (пагинация `limit`, `cursor`), обложки (до 3 постеров), прогресс |
| GET | `/collections/{id}` | коллекция + элементы (`?status=`, `?include_excluded=`) |
| PATCH | `/collections/{id}` | название, описание, закрепление, `sort_order`; `If-Match: version` |
| DELETE | `/collections/{id}` | мягкое удаление |
| POST | `/collections/{id}/items` | вручную добавить произведение (`media_item_id`), либо вернуть исключённое |
| PATCH | `/collections/{id}/items/{item_id}` | `watch_status`, `is_pinned`, `is_excluded`, `sort_order` |
| DELETE | `/collections/{id}/items/{item_id}` | исключить (то же, что `is_excluded=true`) |
| POST | `/collections/reorder` | порядок коллекций на витрине |
| POST | `/collections/{id}/items/reorder` | порядок элементов |
| POST | `/generations` | запустить `create/append/refine/rebuild` → 202 + job |
| GET | `/generations/{id}` | статус и предпросмотр (дифф) |
| POST | `/generations/{id}/apply` | принять результат (с `excluded_candidates`) |
| POST | `/generations/{id}/cancel` | отменить |
| GET | `/collections/{id}/revisions` | история |
| POST | `/collections/{id}/revisions/{rid}/restore` | восстановить |
| GET | `/media/{id}` | детали произведения + рейтинги |

Отличия от черновика ТЗ: `generate/refine/rebuild` объединены в `/generations` (см. architecture.md, решение 3); добавлены `/config`, `reorder`, `apply`, `cancel`.

## Этапы и проверяемые задачи

**Этап 1 — анализ и проектирование** ✅ документы, `CLAUDE.md`, проверка окружения.

**Этап 2 — вертикальный срез** ✅
1. ✅ Backend: каркас, конфиг, БД, модели, миграция, `/health`.
2. ✅ Demo: каталог + LLM, пайплайн create → preview → apply.
3. ✅ Коллекции: список, получение, статус просмотра, прогресс.
4. ✅ Тесты backend.
5. ✅ Android: каркас, тема/токены, главная витрина с пустым состоянием.
6. ✅ Android: создание коллекции, экран коллекции, отметка просмотренным.
7. ✅ Проверка на эмуляторе Android TV, перезапуск приложения (данные сохраняются).

**Этап 3 — реальные интеграции** ⚠️ реализованы и покрыты тестами на сконструированных ответах; **на живых API не проверены** (нет ключей): TMDB, Anthropic-адаптер, валидация/нормализация, обработка ошибок и таймаутов, разделение demo/real.

**Этап 4 — редактирование и история** ✅ backend и Android-UI: append / refine / rebuild с предпросмотром, закрепление, исключение, ручной порядок. ⚠️ Ревизии и восстановление — только в API (UI нет).

**Этап 5 — полировка и проверка** ✅ D-pad-проход по всем экранам на эмуляторе, состояния загрузки/ошибок/пустоты, тесты (backend 104, Android JVM 56, Android UI 24), README. ⚠️ Физическое устройство не проверялось.

## Команды

Backend (из `backend/`):
```
uv sync
uv run python scripts/dev_db.py          # локальный PostgreSQL без Docker
uv run alembic upgrade head
uv run uvicorn app.main:app --reload
uv run pytest
```
Android (из `android/`, без прокси-переменных):
```
env -u HTTP_PROXY -u HTTPS_PROXY -u http_proxy -u https_proxy ./gradlew assembleDebug
env -u HTTP_PROXY -u HTTPS_PROXY -u http_proxy -u https_proxy ./gradlew testDebugUnitTest
env -u HTTP_PROXY -u HTTPS_PROXY -u http_proxy -u https_proxy ./gradlew connectedDebugAndroidTest   # нужен запущенный эмулятор
```
