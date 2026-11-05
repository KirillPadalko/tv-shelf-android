#!/usr/bin/env bash
# Деплой backend на VPS в отдельные контейнеры (backend + PostgreSQL) одной командой.
#
#   ./deploy/deploy.sh root@89.125.30.60 [/opt/shelf]
#
# Скрипт запускается у ВАС: пароль SSH и API-ключи вводите вы сами, они нигде не сохраняются в
# репозитории. Пароль спрашивается один раз (соединение переиспользуется). Ключи запрашиваются
# только если на сервере ещё нет .env; в .env они попадают с правами 600.
set -euo pipefail

HOST="${1:?Использование: $0 user@host [каталог на сервере]}"
DIR="${2:-/opt/shelf}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
CTL="/tmp/shelf-deploy-ssh-$$"
SSH=(ssh -o ControlMaster=auto -o ControlPath="$CTL" -o ControlPersist=15m)

cleanup() { "${SSH[@]}" -O exit "$HOST" >/dev/null 2>&1 || true; }
trap cleanup EXIT

echo "→ Подключение к $HOST (введите пароль SSH, если спросит)"
"${SSH[@]}" "$HOST" 'echo "  подключено: $(uname -srm)"'

echo "→ Проверка Docker на сервере"
"${SSH[@]}" "$HOST" '
  if ! command -v docker >/dev/null 2>&1; then
    echo "  Docker не найден — устанавливаю официальным скриптом get.docker.com"
    curl -fsSL https://get.docker.com | sh
  fi
  docker compose version >/dev/null 2>&1 || { echo "Нет плагина docker compose"; exit 1; }
  docker --version'

echo "→ Копирование проекта в $DIR (без android, .env, тестов и кэшей)"
"${SSH[@]}" "$HOST" "mkdir -p '$DIR'"
# COPYFILE_DISABLE и --no-xattrs: без служебных macOS-файлов «._имя» (они бинарные и ломают Alembic).
COPYFILE_DISABLE=1 tar --no-xattrs --exclude='._*' -czf - -C "$ROOT" \
  --exclude='./android' --exclude='./dist' --exclude='./.git' --exclude='./docs' \
  --exclude='./backend/.venv' --exclude='./backend/.dev-pgdata' --exclude='./backend/tests' \
  --exclude='*/__pycache__' --exclude='*/.pytest_cache' --exclude='*/.ruff_cache' \
  --exclude='.env' --exclude='.DS_Store' \
  . | "${SSH[@]}" "$HOST" "tar xzf - -C '$DIR' && find '$DIR' -name '._*' -type f -delete"

echo "→ Настройка .env на сервере"
if "${SSH[@]}" "$HOST" "test -f '$DIR/.env'"; then
  echo "  .env уже есть — оставляю как есть (ключи не трогаю)"
else
  read -r -s -p "  Ключ LLM (DeepSeek), ввод скрыт: " LLM_KEY; echo
  [ -n "$LLM_KEY" ] || { echo "Ключ LLM пуст — прерываю"; exit 1; }
  read -r -s -p "  Токен TMDB (Enter — пропустить, будет режим без проверки): " TMDB_KEY; echo
  PG_PASS="$(openssl rand -hex 16)"
  ACCESS="$(openssl rand -hex 24)"
  {
    echo "POSTGRES_PASSWORD=$PG_PASS"
    echo "ACCESS_TOKEN=$ACCESS"
    echo "SHELF_PORT=8000"
    echo "LLM_PROVIDER=deepseek"
    echo "LLM_API_KEY=$LLM_KEY"
    echo "LLM_MODEL=deepseek-chat"
    echo "TMDB_API_KEY=$TMDB_KEY"
    echo "LOG_FORMAT=json"
  } | "${SSH[@]}" "$HOST" "umask 077 && cat > '$DIR/.env' && chmod 600 '$DIR/.env'"
  unset LLM_KEY TMDB_KEY PG_PASS ACCESS
  echo "  .env создан (права 600)"
fi

echo "→ Выбор свободного порта"
# Свой прежний контейнер останавливаем: иначе он сам занимает порт при повторном деплое.
"${SSH[@]}" "$HOST" "cd '$DIR' && docker compose stop backend >/dev/null 2>&1 || true"
PORT="$("${SSH[@]}" "$HOST" "
  cd '$DIR'
  p=\$(grep '^SHELF_PORT=' .env | cut -d= -f2-); p=\${p:-8000}
  start=\$p
  while ss -ltn | awk '{print \$4}' | grep -Eq \"[:.]\$p\\\$\"; do p=\$((p+1)); [ \$p -gt \$((start+50)) ] && { echo 'нет свободного порта' >&2; exit 1; }; done
  if grep -q '^SHELF_PORT=' .env; then sed -i \"s/^SHELF_PORT=.*/SHELF_PORT=\$p/\" .env; else echo \"SHELF_PORT=\$p\" >> .env; fi
  echo \$p")"
echo "  порт backend: $PORT"

# Публичный адрес нужен, чтобы отдавать постеры через сам сервер: image.tmdb.org бывает заблокирован.
HOST_PUBLIC="${HOST#*@}"
"${SSH[@]}" "$HOST" "cd '$DIR' && { grep -v '^PUBLIC_BASE_URL=' .env > .env.new || true; } && echo 'PUBLIC_BASE_URL=http://$HOST_PUBLIC:$PORT' >> .env.new && mv .env.new .env && chmod 600 .env"
echo "  PUBLIC_BASE_URL=http://$HOST_PUBLIC:$PORT"

echo "→ Открытие порта $PORT в ufw (если он включён)"
"${SSH[@]}" "$HOST" "if command -v ufw >/dev/null 2>&1 && ufw status | grep -q 'Status: active'; then ufw allow $PORT/tcp; else echo '  ufw не активен — пропускаю'; fi"

echo "→ Сборка и запуск контейнеров"
"${SSH[@]}" "$HOST" "cd '$DIR' && docker compose up -d --build"

echo "→ Ожидание готовности backend"
for i in $(seq 1 40); do
  if "${SSH[@]}" "$HOST" "curl -fsS http://localhost:$PORT/health" 2>/dev/null; then
    echo; echo "✅ Backend запущен"; break
  fi
  [ "$i" = 40 ] && { echo; echo "❌ Не поднялся. Логи: ssh $HOST 'cd $DIR && docker compose logs --tail=80 backend'"; exit 1; }
  sleep 3
done

HOST_ONLY="${HOST#*@}"
echo
echo "Дальше:"
echo "  • Проверка снаружи:   curl http://$HOST_ONLY:$PORT/health"
echo "  • Сборка APK под VPS: ./deploy/build_apk.sh $HOST"
echo "  • Логи:               ssh $HOST 'cd $DIR && docker compose logs -f backend'"
