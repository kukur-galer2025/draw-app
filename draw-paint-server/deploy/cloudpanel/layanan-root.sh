#!/usr/bin/env bash
# Sekali saja, sebagai root, sesudah pasang.sh: menjalankan server realtime dan antrean lewat Supervisor.
# Hanya menambah /etc/supervisor/conf.d/drawpaint.conf; layanan situs lain tidak dimulai ulang.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
. "$HERE/config.sh"

if [ "$(id -u)" != 0 ]; then echo "Jalankan sebagai root."; exit 1; fi
if [ ! -f "$APP_DIR/artisan" ]; then echo "Jalankan pasang.sh sebagai $SITE_USER dulu."; exit 1; fi

sed -e "s#@PHP@#$(command -v "$PHP_BIN")#g; s#@APP@#$APP_DIR#g; s#@USER@#$SITE_USER#g; s#@HOME@#$SITE_HOME#g; s#@PORT@#$REVERB_PORT#g" \
  "$HERE/supervisor.conf" > /etc/supervisor/conf.d/drawpaint.conf
supervisorctl reread
supervisorctl update drawpaint-reverb drawpaint-queue
sleep 4
supervisorctl status drawpaint-reverb drawpaint-queue
