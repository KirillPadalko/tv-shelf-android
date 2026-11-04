"""Локальный PostgreSQL без Docker (для разработки на машине без Docker).

Запускает настоящий PostgreSQL 16 из пакета pgserver, создаёт БД `shelf` и печатает
DATABASE_URL. Процесс остаётся запущенным до Ctrl+C; данные лежат в backend/.dev-pgdata.

    uv run python scripts/dev_db.py
"""

import signal
import sys
import time
from pathlib import Path

import pgserver

DATA_DIR = Path(__file__).resolve().parent.parent / ".dev-pgdata"
DB_NAME = "shelf"


def main() -> int:
    server = pgserver.get_server(DATA_DIR, cleanup_mode=None)
    existing = server.psql(f"select 1 from pg_database where datname = '{DB_NAME}';")
    if "1 row" not in existing:
        server.psql(f"create database {DB_NAME};")
    socket_dir = server.get_uri().split("host=")[-1]
    url = f"postgresql+psycopg:///{DB_NAME}?host={socket_dir}&user=postgres"
    print("DATABASE_URL=" + url, flush=True)
    print("PostgreSQL запущен. Ctrl+C для остановки.", file=sys.stderr)
    signal.signal(signal.SIGTERM, lambda *_: sys.exit(0))
    try:
        while True:
            time.sleep(3600)
    except (KeyboardInterrupt, SystemExit):
        server.cleanup()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
