#!/usr/bin/env bash
# Memasang kode baru sebagai user situs. Versi lama tetap jalan sampai versi baru siap.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
. "$HERE/config.sh"
umask 007
cd "$INCOMING"
mkdir -p bootstrap/cache storage/app/private storage/logs storage/framework/{cache/data,sessions,views}

if [ -f "$APP_DIR/.env" ]; then
  cp "$APP_DIR/.env" .env
else
  cp deploy/cloudpanel/env.example .env
  sed -i "s/^DB_PASSWORD=.*/DB_PASSWORD=$(cat "$DB_PASS_FILE")/
s/^REVERB_APP_ID=.*/REVERB_APP_ID=$(shuf -i 100000-999999 -n 1)/
s/^REVERB_APP_KEY=.*/REVERB_APP_KEY=$(openssl rand -hex 10)/
s/^REVERB_APP_SECRET=.*/REVERB_APP_SECRET=$(openssl rand -hex 20)/" .env
  NEW_ENV=1
fi
chmod 600 .env

echo "> Composer"
"$PHP_BIN" "$(command -v composer)" install --no-dev --optimize-autoloader --no-interaction --no-progress
[ "${NEW_ENV:-0}" = 1 ] && "$PHP_BIN" artisan key:generate --force

echo "> Mengganti versi"
if [ -f "$APP_DIR/artisan" ]; then (cd "$APP_DIR" && "$PHP_BIN" artisan down --retry=5) || true; fi
rm -rf "$PREVIOUS"
if [ -f "$APP_DIR/artisan" ]; then rm -rf storage; mv "$APP_DIR/storage" storage; fi
mv "$APP_DIR" "$PREVIOUS"
mv "$INCOMING" "$APP_DIR"
cd "$APP_DIR"
chmod 770 "$APP_DIR" public

"$PHP_BIN" artisan migrate --force
"$PHP_BIN" artisan optimize
"$PHP_BIN" artisan up
"$PHP_BIN" artisan reverb:restart
"$PHP_BIN" artisan queue:restart

if command -v crontab >/dev/null; then
  { crontab -l 2>/dev/null | grep -v '# drawpaint$' || true
    echo "* * * * * cd $APP_DIR && $PHP_BIN artisan schedule:run >/dev/null 2>&1 # drawpaint"
    echo "30 2 * * * bash $APP_DIR/deploy/cloudpanel/backup.sh >> $SITE_HOME/drawpaint-backup.log 2>&1 # drawpaint"
  } | crontab -
fi
echo "> Kode terpasang: $("$PHP_BIN" artisan --version)"
