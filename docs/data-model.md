# Модель данных

PostgreSQL 16, SQLAlchemy 2.x, миграции Alembic. Все идентификаторы — UUID (серверная генерация), время — `timestamptz` в UTC.

## Сущности

### users
`id`, `install_id` (unique), `created_at`. Все коллекции принадлежат пользователю; `install_id` — анонимный идентификатор установки.

### collections
`id`, `user_id` FK, `title`, `description`, `original_prompt`, `current_prompt`, `status` (`ACTIVE|ARCHIVED`), `data_origin` (`demo|real`), `sort_order`, `is_pinned`, `created_at`, `updated_at`, `version` (int), `deleted_at` (мягкое удаление; восстановление ревизий и защита от потери данных).

Индекс: `(user_id, is_pinned DESC, sort_order, created_at)` — главная витрина.

`current_prompt` — исходный запрос + накопленные уточнения, склеенные детерминированно; сами уточнения лежат в ревизиях.

### media_items
Единая запись каталога: `id`, `source` (`tmdb|demo`), `source_id`, `media_type` (`movie|tv|animation`), `title`, `original_title`, `release_year`, `overview`, `poster_path`, `backdrop_path` (относительные пути каталога, **не** готовые URL), `genres` (JSONB), `runtime`, `countries` (JSONB), `external_ids` (JSONB), `verified` (bool), `metadata_updated_at`.

Ограничение: `UNIQUE (source, source_id)`. Название никогда не ключ. Полный URL постера строится клиентом/сервером из `poster_path` и настроек CDN каталога при выдаче (`poster_url` в API), в БД не хранится.

`animation` — тип представления: в TMDB анимация — это жанр, а не тип, поэтому `media_type` определяется при импорте (жанр «Animation» ⇒ `animation`).

### ratings
Рейтинги отдельно от произведения: `id`, `media_item_id` FK, `source` (`tmdb|imdb|kinopoisk|rotten_tomatoes`), `value`, `scale_max`, `votes`, `fetched_at`, `reliability` (`CONFIRMED|STALE|UNVERIFIED`). `UNIQUE (media_item_id, source)`. Значения разных источников не агрегируются. В MVP заполняется только `tmdb` (vote_average, шкала 10), если каталог TMDB настроен; для демо-режима таблица пуста.

### collection_items
`id`, `collection_id` FK, `media_item_id` FK, `sort_order`, `watch_status` (`UNWATCHED|WATCHED|WATCHLIST`), `is_pinned`, `is_excluded`, `relevance_reason`, `added_by` (`LLM|USER`), `created_at`, `updated_at`.

Ограничения:
- `UNIQUE (collection_id, media_item_id)` — одна строка на пару, дубли невозможны. Исключённое произведение остаётся строкой (для истории и защиты от повторного добавления LLM); повторное добавление исключённого пользователем *возвращает* существующую строку (`is_excluded = false`), а не создаёт новую.
- Отдельный индекс `(collection_id, sort_order)`.
- Исключённые элементы не участвуют в прогрессе и не отдаются в списке по умолчанию.

### watch_status_events
История смены статуса: `id`, `collection_item_id`, `from_status`, `to_status`, `created_at`. Дёшево и нужна для будущей статистики; пишется в той же транзакции, что и смена статуса.

### collection_revisions
`id`, `collection_id`, `revision_number` (`UNIQUE (collection_id, revision_number)`), `operation` (`CREATE|APPEND|REFINE|REBUILD|MANUAL|RESTORE`), `prompt`, `changes` (JSONB — дифф), `snapshot` (JSONB — полное состояние: заголовок, описание, элементы с порядком, закреплением, исключением, статусом), `created_at`.

Решение: **снапшот + дифф**. Дифф нужен для показа «что изменилось», снапшот — для надёжного восстановления без реплея. Размер подборок (≤ ~100 элементов) делает хранение снапшотов приемлемым. Ручные правки (смена порядка, исключение, закрепление, переименование) в ревизии не пишутся каждая отдельно, чтобы не засорять историю: ревизия создаётся перед каждой операцией генерации/восстановления (чтобы можно было откатиться) и после неё. Статусы просмотра при `restore` **не откатываются** (это пользовательский прогресс, а не состав подборки) — переносятся в восстановленную версию по `media_item_id`.

### generation_jobs
Состояние асинхронной генерации: `id`, `user_id`, `collection_id` (nullable для `create`), `operation`, `prompt`, `params` (JSONB: типы контента, число результатов, период, ограничения), `status` (`PENDING|RUNNING|READY|FAILED|APPLIED|CANCELLED`), `preview` (JSONB), `error_code`, `error_message`, `base_version` (версия коллекции на старте), `idempotency_key`, `created_at`, `updated_at`.

Индексы: `UNIQUE (user_id, idempotency_key) WHERE idempotency_key IS NOT NULL`; `UNIQUE (collection_id) WHERE status IN ('PENDING','RUNNING') AND collection_id IS NOT NULL` — одна активная задача на коллекцию.

## Отличия от исходного ТЗ

| Изменение | Причина |
|---|---|
| `collections.deleted_at`, `data_origin` | мягкое удаление; запрет смешения демо и реальных данных |
| `media_items.countries`, `verified` | страна — требование экрана деталей; `verified` отличает подтверждённое каталогом от демо |
| `collection_revisions.snapshot` | надёжное восстановление |
| `ratings`, `watch_status_events`, `generation_jobs` | требования раздела «Каталог и рейтинги», «Статусы», «Долгая генерация» |
| `poster_path` без URL | временные URL не сохраняются (ТЗ §10) |
