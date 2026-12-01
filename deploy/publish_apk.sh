#!/usr/bin/env bash
# Публикует APK на вашем VPS: страница со скачиванием по адресу https://<домен>/tv (под паролем).
#
#   ./deploy/publish_apk.sh root@89.125.30.60 [домен]        # домен по умолчанию mesh-online.org
#   RESET_AUTH=1 ./deploy/publish_apk.sh root@89.125.30.60   # сменить логин/пароль страницы
#   NO_AUTH=1 ./deploy/publish_apk.sh ...                    # страница БЕЗ пароля (в APK зашит ключ API!)
#   APK=путь/к/файлу.apk ./deploy/publish_apk.sh ...         # другой APK (по умолчанию dist/shelf-debug-vps.apk)
#
# Что делает на сервере:
#  1. Кладёт страницу и APK в /opt/shelf-web (хранит 3 последние версии).
#  2. Запускает отдельный маленький контейнер shelf-web (статика, 64 МБ памяти) и подключает его
#     к сети вашего Caddy. Проекты на сервере (coin-radar, jobagent и др.) не меняются.
#  3. Один раз добавляет в Caddyfile домена блок «handle /tv…» с basic-auth. Перед правкой делается
#     копия Caddyfile.bak-shelf-*, конфиг проверяется (caddy validate); при ошибке правка откатывается.
#  4. Проверяет, что главная страница сайта отвечает так же, как до правки.
#
# Пароль SSH и пароль страницы вводите вы; они не сохраняются в репозитории. В APK зашит ключ доступа
# к API, поэтому открывать страницу без пароля нельзя.
set -euo pipefail

HOST="${1:?Использование: $0 user@host [домен]}"
DOMAIN="${2:-mesh-online.org}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
APK="${APK:-$ROOT/dist/shelf-debug-vps.apk}"
WEB_DIR="${WEB_DIR:-/opt/shelf-web}"
CADDY="${CADDY_CONTAINER:-coin-radar-server-caddy-1}"
CTL="/tmp/shelf-publish-ssh-$$"
SSH=(ssh -o ControlMaster=auto -o ControlPath="$CTL" -o ControlPersist=10m)
TMP="$(mktemp -d)"

cleanup() {
  "${SSH[@]}" -O exit "$HOST" >/dev/null 2>&1 || true
  rm -rf "$TMP"
}
trap cleanup EXIT

[ -f "$APK" ] || { echo "Нет файла $APK — сначала ./deploy/build_apk.sh $HOST"; exit 1; }
command -v htpasswd >/dev/null || { echo "Нужен htpasswd (есть в macOS: /usr/sbin/htpasswd)"; exit 1; }

echo "→ Подключение к $HOST (введите пароль SSH)"
"${SSH[@]}" "$HOST" 'echo "  подключено: $(uname -srm)"'

echo "→ Проверка Caddy ($CADDY) и Caddyfile"
"${SSH[@]}" "$HOST" "docker inspect '$CADDY' >/dev/null 2>&1" ||
  { echo "Контейнер $CADDY не найден (задайте CADDY_CONTAINER=имя)"; exit 1; }
HAS_BLOCK=no
"${SSH[@]}" "$HOST" "docker exec '$CADDY' grep -q 'shelf-tv (managed' /etc/caddy/Caddyfile" && HAS_BLOCK=yes
NEED_AUTH=no
if [ "$HAS_BLOCK" = no ] || [ "${RESET_AUTH:-0}" = 1 ] || [ "${NO_AUTH:-0}" = 1 ]; then NEED_AUTH=yes; fi

USER_=""; PW=""; HASH=""
if [ "${NO_AUTH:-0}" = 1 ]; then
  echo "→ Режим NO_AUTH: страница /tv будет открыта без пароля"
elif [ "$NEED_AUTH" = yes ]; then
  echo "→ Доступ к странице /tv (basic-auth)"
  read -r -p "  Логин [shelf]: " USER_; USER_="${USER_:-shelf}"
  read -r -s -p "  Пароль (не короче 8 символов, ввод скрыт): " PW; echo
  read -r -s -p "  Повторите пароль: " PW2; echo
  [ "$PW" = "$PW2" ] || { echo "Пароли не совпали"; exit 1; }
  [ "${#PW}" -ge 8 ] || { echo "Пароль слишком короткий"; exit 1; }
  # bcrypt-хэш считается у вас; пароль в аргументы процесса не попадает (читается из stdin).
  HASH="$(printf '%s' "$PW" | htpasswd -niBC 10 "$USER_" | cut -d: -f2- | tr -d '\n' | sed 's/^\$2y\$/$2a$/')"
  [ -n "$HASH" ] || { echo "Не удалось посчитать хэш пароля"; exit 1; }
fi

echo "→ Главная страница сайта до правки"
BEFORE="$(curl -s -o /dev/null -w '%{http_code}' --max-time 15 "https://$DOMAIN/" || echo ERR)"
echo "  https://$DOMAIN/ → $BEFORE"

echo "→ Подготовка страницы"
STAMP="$(date +%Y%m%d-%H%M)"
SHA="$(shasum -a 256 "$APK" | cut -d' ' -f1)"
SIZE_MB="$(awk -v s="$(stat -f%z "$APK")" 'BEGIN{printf "%.1f", s/1048576}')"
mkdir -p "$TMP/tv"
cp "$APK" "$TMP/tv/shelf-$STAMP.apk"
cp "$APK" "$TMP/tv/shelf-latest.apk"
sed -e "s/__STAMP__/$STAMP/" -e "s/__SIZE__/$SIZE_MB/" -e "s/__SHA__/$SHA/" \
  "$ROOT/deploy/tv_page.html" > "$TMP/tv/index.html"

echo "→ Копирование на сервер ($WEB_DIR)"
COPYFILE_DISABLE=1 tar --no-xattrs --exclude='._*' -czf - -C "$TMP" tv |
  "${SSH[@]}" "$HOST" "mkdir -p '$WEB_DIR/site' && tar xzf - -C '$WEB_DIR/site' &&
    find '$WEB_DIR' -name '._*' -type f -delete &&
    cd '$WEB_DIR/site/tv' && ls -1t shelf-[0-9]*.apk | tail -n +4 | xargs -r rm -f &&
    ls -1 '$WEB_DIR/site/tv'"

echo "→ Контейнер shelf-web и сеть Caddy"
ARGS="$(printf '%q ' "$WEB_DIR" "$CADDY")"
"${SSH[@]}" "$HOST" "bash -s -- $ARGS" <<'REMOTE'
set -euo pipefail
WEB_DIR="$1"; CADDY="$2"
cat > "$WEB_DIR/Caddyfile" <<'CF'
{
	admin off
	auto_https off
}
:8080 {
	root * /srv
	@apk path *.apk
	header @apk Content-Type application/vnd.android.package-archive
	header @apk Content-Disposition "attachment; filename=shelf.apk"
	file_server
}
CF
docker rm -f shelf-web >/dev/null 2>&1 || true
docker run -d --name shelf-web --restart unless-stopped --memory 64m \
  --cap-drop ALL --cap-add NET_BIND_SERVICE --security-opt no-new-privileges \
  -v "$WEB_DIR/site:/srv:ro" -v "$WEB_DIR/Caddyfile:/etc/caddy/Caddyfile:ro" \
  caddy:latest >/dev/null
for n in $(docker inspect "$CADDY" --format '{{range $k,$v := .NetworkSettings.Networks}}{{$k}} {{end}}'); do
  case "$n" in bridge|host|none) continue ;; esac
  docker network connect "$n" shelf-web 2>/dev/null || true
  echo "  shelf-web подключён к сети $n"
done
sleep 2
if [ "$(docker inspect -f '{{.State.Running}}' shelf-web 2>/dev/null)" != true ]; then
  echo "  ✗ shelf-web не запустился. Логи:"; docker logs --tail 15 shelf-web 2>&1 | sed 's/^/    /'; exit 1
fi
# Тот же путь, что пойдёт от Caddy: имя контейнера в его сети.
if docker exec "$CADDY" wget -q -O /dev/null http://shelf-web:8080/tv/shelf-latest.apk; then
  echo "  ✓ Caddy видит shelf-web и отдаёт APK"
else
  echo "  ✗ Caddy не достучался до shelf-web:8080"; docker logs --tail 10 shelf-web 2>&1 | sed 's/^/    /'; exit 1
fi
REMOTE

if [ "$NEED_AUTH" = yes ]; then
  echo "→ Подключение /tv в Caddyfile домена $DOMAIN (с резервной копией и проверкой)"
  ARGS="$(printf '%q ' "$DOMAIN" "$CADDY" "$USER_" "$HASH")"
  "${SSH[@]}" "$HOST" "bash -s -- $ARGS" <<'REMOTE'
set -euo pipefail
DOMAIN="$1"; CADDY="$2"; U="$3"; H="$4"
CF="$(docker inspect "$CADDY" --format '{{range .Mounts}}{{if eq .Destination "/etc/caddy/Caddyfile"}}{{.Source}}{{end}}{{end}}')"
[ -f "$CF" ] || { echo "Не нашёл Caddyfile на хосте"; exit 1; }
BAK="$CF.bak-shelf-$(date +%s)"
cp -p "$CF" "$BAK"
echo "  резервная копия: $BAK"
RE="^${DOMAIN//./\\.} {"
grep -q "$RE" "$CF" || { echo "В Caddyfile нет блока '$DOMAIN {'"; exit 1; }
SNIP="$(mktemp)"; WORK="$(mktemp)"; umask 077
# Старый блок (если меняем пароль) вырезаем.
sed '/# >>> shelf-tv (managed/,/# <<< shelf-tv/d' "$CF" > "$WORK"
{
  printf '\t# >>> shelf-tv (managed by deploy/publish_apk.sh)\n'
  printf '\t@shelftv path /tv /tv/*\n'
  printf '\thandle @shelftv {\n'
  printf '\t\theader Cache-Control "no-store"\n'
  if [ -n "$U" ]; then printf '\t\tbasic_auth {\n\t\t\t%s %s\n\t\t}\n' "$U" "$H"; fi
  printf '\t\treverse_proxy shelf-web:8080\n'
  printf '\t}\n'
  printf '\t# <<< shelf-tv\n'
} > "$SNIP"
NEW="$(mktemp)"
sed "/$RE/r $SNIP" "$WORK" > "$NEW"
# Пишем в тот же inode: файл смонтирован в контейнер, замена файла (mv) осталась бы незамеченной.
cat "$NEW" > "$CF"
rm -f "$SNIP" "$WORK" "$NEW"
if ! docker exec "$CADDY" caddy validate --config /etc/caddy/Caddyfile --adapter caddyfile >/dev/null 2>&1; then
  echo "  Caddy не принял конфиг — возвращаю прежний"
  cat "$BAK" > "$CF"
  exit 1
fi
docker exec "$CADDY" caddy reload --config /etc/caddy/Caddyfile --adapter caddyfile >/dev/null 2>&1 ||
  { echo "  reload не удался — возвращаю прежний конфиг"; cat "$BAK" > "$CF"; docker exec "$CADDY" caddy reload --config /etc/caddy/Caddyfile --adapter caddyfile >/dev/null 2>&1 || true; exit 1; }
echo "  Caddy перечитал конфиг"
REMOTE
else
  echo "→ Блок /tv в Caddyfile уже есть — оставляю (сменить пароль: RESET_AUTH=1)"
fi

echo "→ Проверка снаружи"
sleep 2
AFTER="$(curl -s -o /dev/null -w '%{http_code}' --max-time 15 "https://$DOMAIN/" || echo ERR)"
NOAUTH="$(curl -s -o /dev/null -w '%{http_code}' --max-time 15 "https://$DOMAIN/tv/" || echo ERR)"
echo "  https://$DOMAIN/    → $AFTER (до правки: $BEFORE)"
if [ "${NO_AUTH:-0}" = 1 ]; then echo "  https://$DOMAIN/tv/ без пароля → $NOAUTH (ожидается 200)"; else echo "  https://$DOMAIN/tv/ без пароля → $NOAUTH (ожидается 401)"; fi
if [ -n "$PW" ]; then
  RES="$(printf 'user = "%s:%s"\n' "$USER_" "$PW" |
    curl -s -K - -o /dev/null -w '%{http_code} %{size_download}' --max-time 90 "https://$DOMAIN/tv/shelf-latest.apk" || echo ERR)"
  echo "  APK с паролем → $RES (ожидается 200 и $(stat -f%z "$APK") байт)"
fi
[ "$AFTER" = "$BEFORE" ] || echo "  ⚠ Главная страница отвечает иначе, чем раньше — проверьте сайт; прежний Caddyfile: Caddyfile.bak-shelf-* на сервере"

echo
echo "✅ Готово: https://$DOMAIN/tv/"
echo "   Обновить APK позже: ./deploy/build_apk.sh $HOST && ./deploy/publish_apk.sh $HOST"
