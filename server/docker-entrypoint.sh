#!/bin/sh
set -e
echo "[entrypoint] Применяю миграции БД..."
node scripts/migrate.mjs
echo "[entrypoint] Запускаю Next..."
exec node server.js
