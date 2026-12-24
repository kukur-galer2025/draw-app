#!/usr/bin/env bash
# Dijalankan deploy.sh di VPS. Sebagai root: juga membuat database dan layanan Supervisor milik Draw Paint.
# Tidak mengubah Nginx, firewall, PHP, Redis, atau situs lain.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
. "$HERE/config.sh"

if [ "$(id -u)" != 0 ]; then
  exec bash "$HERE/app.sh"
fi

if [ ! -f "$DB_PASS_FILE" ]; then
  echo "> Membuat database $DB_NAME"
  pass="$(openssl rand -hex 24)"
  clpctl db:add --domainName="$DOMAIN" --databaseName="$DB_NAME" --databaseUserName="$DB_NAME" --databaseUserPassword="$pass"
  (umask 077; printf '%s' "$pass" > "$DB_PASS_FILE")
  chown "$SITE_USER:$SITE_USER" "$DB_PASS_FILE"
fi

chown -R "$SITE_USER:$SITE_USER" "$INCOMING"
cd "$SITE_HOME"
runuser -u "$SITE_USER" -- env HOME="$SITE_HOME" bash "$HERE/app.sh"

echo "> Layanan realtime dan antrean (Supervisor)"
CONF=/etc/supervisor/conf.d/drawpaint.conf
sed -e "s#@PHP@#$(command -v "$PHP_BIN")#g; s#@APP@#$APP_DIR#g; s#@USER@#$SITE_USER#g; s#@HOME@#$SITE_HOME#g; s#@PORT@#$REVERB_PORT#g" \
  "$APP_DIR/deploy/cloudpanel/supervisor.conf" > "$CONF"
supervisorctl reread
# Dengan nama grup, supaya layanan situs lain tidak ikut dimulai ulang.
supervisorctl update drawpaint-reverb drawpaint-queue
sleep 3
supervisorctl status drawpaint-reverb drawpaint-queue
