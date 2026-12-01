# Задание для Movie Home Server: стриминг файлов библиотеки

Приложение Shelf на Android TV запускает просмотр во внешнем плеере (VLC и др.). Плеер на приставке не видит
диск сервера, поэтому `file_path` из `/api/library` (`D:\Downloads\Movies\...`) ему бесполезен. Нужен
HTTP-эндпоинт, который отдаёт сам файл. Приложение формирует адрес так:

```
{адрес сервера}/api/library/{id}/stream
```

и передаёт его системному плееру (`ACTION_VIEW`, `video/*`). Сервер только в локальной сети.

## 1. Контракт

```
GET  /api/library/{id}/stream
HEAD /api/library/{id}/stream
```

| Ситуация | Ответ |
|---|---|
| Запись есть, файл на диске, заголовка `Range` нет | `200`, тело — весь файл |
| Есть `Range: bytes=START-END` (или `bytes=START-`, `bytes=-N`) | `206`, `Content-Range: bytes START-END/SIZE`, тело — этот отрезок |
| Диапазон за пределами файла | `416`, `Content-Range: bytes */SIZE` |
| Записи нет, файл удалён или лежит вне каталога загрузок | `404` `{"detail": "..."}` |

Обязательные заголовки успешных ответов:

- `Accept-Ranges: bytes` — без поддержки диапазонов в VLC не работает перемотка, а часть плееров не
  начинает воспроизведение;
- `Content-Length` — длина отдаваемого тела (для `206` — длина отрезка);
- `Content-Type` — по расширению: `.mkv` → `video/x-matroska`, `.mp4`/`.m4v` → `video/mp4`, `.avi` →
  `video/x-msvideo`, `.mov` → `video/quicktime`, `.webm` → `video/webm`, `.ts` → `video/mp2t`;
  иначе `application/octet-stream`;
- `Content-Disposition: inline; filename*=UTF-8''<имя файла, percent-encoded>` — имя файла нужно плееру
  для заголовка и определения контейнера; в имени бывают кириллица и скобки.

Остальные требования:

1. **Файл выбирается только по `id` записи библиотеки.** Путь от клиента не принимается. Перед отдачей
   путь из базы приводится к абсолютному (`resolve()`) и проверяется, что он лежит внутри
   `download.dir` из конфигурации и что это обычный файл. Иначе `404`.
2. **Отдача потоком, кусками** (256–512 КБ), без загрузки файла в память: фильмы весят десятки ГБ.
3. **Без аутентификации**, как и остальной API, поэтому сервер не должен быть доступен из интернета.
4. Не блокировать event loop: чтение диска либо в sync-обработчике (FastAPI запускает его в пуле
   потоков), либо через `anyio`/`run_in_threadpool`.
5. Прервавшееся соединение (плеер закрыл поток или перемотал) — штатная ситуация, не ошибка в логах.
6. Если у сервера есть обратный прокси, он не должен буферизовать ответ целиком
   (`proxy_buffering off` в nginx).

## 2. Эталонная реализация на FastAPI

Не зависит от версии Starlette (не использует `FileResponse`). Имена `get_library_item` и
`settings.download_dir` замените на свои.

```python
import re
from collections.abc import Iterator
from pathlib import Path
from urllib.parse import quote

from fastapi import APIRouter, HTTPException, Request, Response
from fastapi.responses import StreamingResponse

router = APIRouter()

CHUNK = 512 * 1024
VIDEO_TYPES = {
    ".mkv": "video/x-matroska", ".mp4": "video/mp4", ".m4v": "video/mp4",
    ".avi": "video/x-msvideo", ".mov": "video/quicktime", ".webm": "video/webm",
    ".ts": "video/mp2t",
}


def _parse_range(header: str, size: int) -> tuple[int, int] | None:
    """None — заголовок не диапазон (отдаём файл целиком); ValueError — диапазон невыполним (416)."""
    m = re.fullmatch(r"bytes=(\d*)-(\d*)", header.strip())
    if not m or (m[1] == "" and m[2] == ""):
        return None
    if m[1] == "":  # bytes=-N: последние N байт
        start, end = max(size - int(m[2]), 0), size - 1
    else:
        start, end = int(m[1]), (int(m[2]) if m[2] else size - 1)
    end = min(end, size - 1)
    if start >= size or start > end:
        raise ValueError
    return start, end


def _chunks(path: Path, start: int, end: int) -> Iterator[bytes]:
    with path.open("rb") as f:
        f.seek(start)
        left = end - start + 1
        while left > 0:
            data = f.read(min(CHUNK, left))
            if not data:
                break
            left -= len(data)
            yield data


@router.api_route("/api/library/{item_id}/stream", methods=["GET", "HEAD"])
def stream_library_item(item_id: int, request: Request):
    item = get_library_item(item_id)  # запись библиотеки или None
    if item is None:
        raise HTTPException(404, "Нет такой записи библиотеки")

    root = Path(settings.download_dir).resolve()
    path = Path(item.file_path).resolve()
    if not path.is_relative_to(root) or not path.is_file():
        raise HTTPException(404, "Файл не найден на диске")

    size = path.stat().st_size
    headers = {
        "Accept-Ranges": "bytes",
        "Content-Disposition": f"inline; filename*=UTF-8''{quote(path.name)}",
    }
    media_type = VIDEO_TYPES.get(path.suffix.lower(), "application/octet-stream")

    status, start, end = 200, 0, size - 1
    if "range" in request.headers:
        try:
            parsed = _parse_range(request.headers["range"], size)
        except ValueError:
            return Response(status_code=416, headers={"Content-Range": f"bytes */{size}"})
        if parsed:
            status, (start, end) = 206, parsed
            headers["Content-Range"] = f"bytes {start}-{end}/{size}"

    headers["Content-Length"] = str(end - start + 1)
    if request.method == "HEAD":
        return Response(status_code=status, headers=headers, media_type=media_type)
    return StreamingResponse(
        _chunks(path, start, end), status_code=status, headers=headers, media_type=media_type
    )
```

## 3. Как проверить

```bash
# заголовки без тела: 200, Accept-Ranges: bytes, верные Content-Length и Content-Type
curl -sI http://<сервер>:8000/api/library/1/stream

# один байт из начала: 206 и Content-Range: bytes 0-0/<размер>
curl -s -o /dev/null -D - -r 0-0 http://<сервер>:8000/api/library/1/stream

# перемотка в конец: 206, тело — ровно последние 1000 байт
curl -s -r -1000 http://<сервер>:8000/api/library/1/stream | wc -c

# диапазон за концом файла: 416
curl -s -o /dev/null -w '%{http_code}\n' -r 99999999999- http://<сервер>:8000/api/library/1/stream

# чужого пути не достать: 404
curl -s -o /dev/null -w '%{http_code}\n' http://<сервер>:8000/api/library/999/stream
```

Затем откройте адрес в VLC на компьютере («Медиа → Открыть URL»): воспроизведение и перемотка
должны работать.

## 4. Что делает клиент

- Перед запуском плеера отправляет `GET … Range: bytes=0-0` и считает стриминг доступным, если ответ
  `2xx`. На `404` показывает «Файл не найден на сервере», на `405`/`404` для всех записей —
  «Сервер не поддерживает стриминг: добавьте эндпоинт из docs/home-server-streaming.md».
- Затем вызывает системный `ACTION_VIEW` с адресом и типом `video/*`. Если на приставке нет плеера,
  показывает подсказку установить VLC.
- Клиент не делает ничего, что меняло бы библиотеку: не удаляет и не переименовывает файлы.
