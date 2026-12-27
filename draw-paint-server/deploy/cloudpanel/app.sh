#!/usr/bin/env bash
# Dijalankan pasang.sh sebagai user situs. Versi lama tetap jalan sampai versi baru siap.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
. "$HERE/config.sh"
umask 007
cd "$INCOMING"
mkdir -p bootstrap/cache storage/app/private storage/logs storage/framework/{cache/data,sessions,views}

if [ -f "$APP_DIR/.env" ]; then
  cp "$APP_DIR/.env" .env
  # Nama pengirim email mengikuti nama aplikasi yang baru. APP_NAME sengaja tetap: ikut membentuk kunci cache dan antrean.
  sed -i 's/^MAIL_FROM_NAME="Draw Paint"$/MAIL_FROM_NAME="Prima-Notes"/' .env
  # Server yang dipasang sebelum ada masuk dengan Google: Client ID-nya masih kosong.
  if ! grep -q '^GOOGLE_CLIENT_ID=.' .env; then
    sed -i '/^GOOGLE_CLIENT_ID=$/d' .env
    printf '\n%s\n' "$(grep '^GOOGLE_CLIENT_ID=' deploy/cloudpanel/env.example)" >> .env
  fi
else
  cp deploy/cloudpanel/env.example .env
  pass="$(cat "$DB_PASS_FILE")" awk '/^DB_PASSWORD=/{print "DB_PASSWORD=\047" ENVIRON["pass"] "\047"; next} {print}' .env > .env.tmp
  mv .env.tmp .env
  sed -i "s/^REVERB_APP_ID=.*/REVERB_APP_ID=$(shuf -i 100000-999999 -n 1)/
s/^REVERB_APP_KEY=.*/REVERB_APP_KEY=$(openssl rand -hex 10)/
s/^REVERB_APP_SECRET=.*/REVERB_APP_SECRET=$(openssl rand -hex 20)/" .env
  NEW_ENV=1
fi
chmod 600 .env

echo "> Composer"
"$PHP_BIN" "$(command -v composer)" install --no-dev --optimize-autoloader --no-interaction --no-progress --no-ansi
[ "${NEW_ENV:-0}" = 1 ] && "$PHP_BIN" artisan key:generate --force

echo "> Mengganti versi"
cd "$SITE_HOME"
# Kalau gagal di tengah jalan, versi lama dipasang lagi (juga file unggahannya).
kembalikan() {
  trap - ERR
  echo "GAGAL. Mengembalikan versi sebelumnya."
  cd "$SITE_HOME"
  if [ -d "$PREVIOUS" ]; then
    if [ -d "$APP_DIR" ]; then rm -rf "$INCOMING"; mv "$APP_DIR" "$INCOMING"; fi
    if [ -f "$PREVIOUS/artisan" ] && [ ! -d "$PREVIOUS/storage" ]; then mv "$INCOMING/storage" "$PREVIOUS/storage"; fi
    mv "$PREVIOUS" "$APP_DIR"
  fi
  if [ -f "$APP_DIR/artisan" ]; then (cd "$APP_DIR" && "$PHP_BIN" artisan optimize && "$PHP_BIN" artisan up) || true; fi
  exit 1
}
if [ -f "$APP_DIR/artisan" ]; then (cd "$APP_DIR" && "$PHP_BIN" artisan down --retry=5) || true; fi
rm -rf "$PREVIOUS"
trap kembalikan ERR
if [ -f "$APP_DIR/artisan" ]; then rm -rf "$INCOMING/storage"; mv "$APP_DIR/storage" "$INCOMING/storage"; fi
mv "$APP_DIR" "$PREVIOUS"
mv "$INCOMING" "$APP_DIR"
cd "$APP_DIR"
chmod 770 "$APP_DIR" public

"$PHP_BIN" artisan migrate --force
"$PHP_BIN" artisan optimize
"$PHP_BIN" artisan up
"$PHP_BIN" artisan reverb:restart
"$PHP_BIN" artisan queue:restart
trap - ERR

if command -v crontab >/dev/null; then
  { crontab -l 2>/dev/null | grep -v '# drawpaint$' || true
    echo "* * * * * cd $APP_DIR && $PHP_BIN artisan schedule:run >/dev/null 2>&1 # drawpaint"
    echo "30 2 * * * bash $APP_DIR/deploy/cloudpanel/backup.sh >> $SITE_HOME/drawpaint-backup.log 2>&1 # drawpaint"
  } | crontab -
fi
echo "> Kode terpasang: $("$PHP_BIN" artisan --version)"
