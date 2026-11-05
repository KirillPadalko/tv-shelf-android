#!/usr/bin/env bash
# Записывает один секрет в .env на сервере (значение вводится скрытно, в argv и историю не попадает),
# перезапускает backend и проверяет /health.
#
#   ./deploy/set_secret.sh root@89.125.30.60 TMDB_API_KEY [/opt/shelf]
#
# Для TMDB нужен «API Read Access Token» (v4, длинный, начинается с eyJ…), а не короткий «API Key» v3.
set -euo pipefail

HOST="${1:?Использование: $0 user@host ИМЯ_ПЕРЕМЕННОЙ [каталог на сервере]}"
KEY="${2:?Укажите имя переменной, например TMDB_API_KEY}"
DIR="${3:-/opt/shelf}"
[[ "$KEY" =~ ^[A-Z][A-Z0-9_]*$ ]] || { echo "Недопустимое имя переменной: $KEY"; exit 1; }

CTL="/tmp/shelf-secret-ssh-$$"
SSH=(ssh -o ControlMaster=auto -o ControlPath="$CTL" -o ControlPersist=5m)
trap '"${SSH[@]}" -O exit "$HOST" >/dev/null 2>&1 || true' EXIT

read -r -s -p "Значение для $KEY (ввод скрыт): " VALUE; echo
[ -n "$VALUE" ] || { echo "Пустое значение — прерываю"; exit 1; }

echo "→ Запись в $DIR/.env"
# Значение идёт через stdin; имя переменной не секретно.
"${SSH[@]}" "$HOST" "cd '$DIR' && umask 077 && IFS= read -r VAL \
  && { grep -v '^$KEY=' .env > .env.new || true; } \
  && printf '%s=%s\n' '$KEY' \"\$VAL\" >> .env.new && mv .env.new .env && chmod 600 .env" <<<"$VALUE"

if [ "$KEY" = "TMDB_API_KEY" ]; then
  echo "→ Проверка: достаёт ли сервер до TMDB с этим токеном"
  CODE="$(printf 'header = "Authorization: Bearer %s"\n' "$VALUE" \
    | "${SSH[@]}" "$HOST" 'curl -s -m 15 -o /dev/null -w "%{http_code}" -K - https://api.themoviedb.org/3/configuration' || true)"
  case "$CODE" in
    200) echo "  TMDB отвечает (200)";;
    401) echo "  ⚠ TMDB ответил 401: токен неверный. Нужен «API Read Access Token» (v4, начинается с eyJ)";;
    000|"") echo "  ⚠ Нет ответа от TMDB с сервера (сеть или блокировка). Backend запущен, но проверка каталога работать не будет";;
    *) echo "  ⚠ TMDB ответил $CODE";;
  esac
fi
unset VALUE

echo "→ Перезапуск backend (пересборка не нужна)"
"${SSH[@]}" "$HOST" "cd '$DIR' && docker compose up -d backend"
PORT="$("${SSH[@]}" "$HOST" "grep '^SHELF_PORT=' '$DIR/.env' | cut -d= -f2-")"; PORT="${PORT:-8000}"
for i in $(seq 1 30); do
  if "${SSH[@]}" "$HOST" "curl -fsS http://localhost:$PORT/health" 2>/dev/null; then echo; echo "✅ Готово"; exit 0; fi
  sleep 3
done
echo "❌ Backend не ответил. Логи: ssh $HOST 'cd $DIR && docker compose logs --tail=60 backend'"; exit 1
