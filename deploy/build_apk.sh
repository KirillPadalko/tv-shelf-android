#!/usr/bin/env bash
# Собирает debug-APK, который ходит на ваш VPS. Токен доступа берётся с сервера по SSH.
#
#   ./deploy/build_apk.sh root@89.125.30.60 [/opt/shelf]
set -euo pipefail

HOST="${1:?Использование: $0 user@host [каталог на сервере]}"
DIR="${2:-/opt/shelf}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
HOST_ONLY="${HOST#*@}"

TOKEN="$(ssh "$HOST" "grep '^ACCESS_TOKEN=' '$DIR/.env' | cut -d= -f2-")"
PORT="$(ssh "$HOST" "grep '^SHELF_PORT=' '$DIR/.env' | cut -d= -f2-")"
PORT="${PORT:-8000}"

export JAVA_HOME="${JAVA_HOME:-/Applications/Android Studio.app/Contents/jbr/Contents/Home}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
cd "$ROOT/android"
# Gradle нужно запускать без прокси-переменных окружения (локальный прокси ломает TLS к Google Maven)
env -u HTTP_PROXY -u HTTPS_PROXY -u http_proxy -u https_proxy \
  ./gradlew assembleDebug -PapiBaseUrl="http://$HOST_ONLY:$PORT/" -PaccessToken="$TOKEN"

mkdir -p "$ROOT/dist"
cp app/build/outputs/apk/debug/app-debug.apk "$ROOT/dist/shelf-debug-vps.apk"
echo "APK: $ROOT/dist/shelf-debug-vps.apk"
