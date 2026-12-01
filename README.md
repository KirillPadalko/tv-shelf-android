# Shelf — персональная кинополка для Android TV

Опишите, что хотите посмотреть, и LLM подберёт фильмы, каталог TMDB подтвердит, что они существуют, а приложение сохранит подборку как коллекцию, которую можно править и отмечать просмотренной. Фильмы из вашей домашней библиотеки запускаются во внешнем плеере (VLC и др.).

```
android/   Kotlin, Compose for TV — приложение для ТВ (пульт)
backend/   FastAPI, PostgreSQL — коллекции, генерация через LLM, каталог TMDB
deploy/    Docker-деплой на VPS, сборка и публикация APK
docs/      руководство, архитектура, модель данных, LLM-пайплайн
```

## Быстрый старт (демо-режим, без ключей)

```bash
cd backend && uv sync && uv run uvicorn app.main:app_factory --factory   # API на :8000
cd android && ./gradlew assembleDebug                                    # APK; эмулятор: http://10.0.2.2:8000
```

Без ключей `TMDB_API_KEY` и `LLM_API_KEY` backend работает в демо-режиме: данные помечены «ДЕМО» и не смешиваются с реальными. Подробные команды (миграции, прокси для Gradle, эмулятор), деплой, настройки и известные ограничения: **[docs/guide.md](docs/guide.md)**.

Тесты: `cd backend && uv run pytest`; `cd android && ./gradlew testDebugUnitTest` (и `connectedDebugAndroidTest` на эмуляторе).
