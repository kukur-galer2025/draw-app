#!/usr/bin/env bash
# Mengaktifkan email (lupa kata sandi) lewat Gmail. Jalankan sebagai user situs, sesudah pasang.sh:
#   bash ~/draw-app/draw-paint-server/deploy/cloudpanel/email.sh
# App password hanya disimpan di .env server, tidak pernah tampil di layar.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
. "$HERE/config.sh"
ENV_FILE="$APP_DIR/.env"

if [ "$(id -un)" != "$SITE_USER" ]; then echo "Jalankan sebagai $SITE_USER, bukan $(id -un)."; exit 1; fi
if [ ! -f "$APP_DIR/app/Console/Commands/TestMail.php" ]; then echo "Jalankan pasang.sh versi terbaru dulu."; exit 1; fi

read -rp "Alamat Gmail pengirim: " email
case "$email" in *[!A-Za-z0-9._+@-]*|*@*@*) echo "Alamat email tidak valid."; exit 1;; ?*@?*.?*) ;; *) echo "Alamat email tidak valid."; exit 1;; esac
read -rsp "Tempel app password (16 huruf) lalu Enter, tidak akan tampil: " pass; echo
pass="$(printf '%s' "$pass" | tr -d '[:space:]')"
if ! [[ "$pass" =~ ^[a-z]{16}$ ]]; then echo "App password Google terdiri dari 16 huruf kecil. Belum ada yang diubah."; exit 1; fi

umask 077
cp -p "$ENV_FILE" "$ENV_FILE.lama"
trap 'rm -f "$ENV_FILE.lama" "$ENV_FILE.baru"' EXIT
email="$email" pass="$pass" awk '
  BEGIN {
    v["MAIL_MAILER"]="smtp"; v["MAIL_HOST"]="smtp.gmail.com"; v["MAIL_PORT"]="587"
    v["MAIL_USERNAME"]=ENVIRON["email"]; v["MAIL_PASSWORD"]=ENVIRON["pass"]
    v["MAIL_FROM_ADDRESS"]="\"" ENVIRON["email"] "\""; v["MAIL_FROM_NAME"]="\"Prima-Notes\""
  }
  { k=$0; sub(/=.*/, "", k); if (k in v) { if (!(k in done)) print k "=" v[k]; done[k]=1; next } print }
  END { for (k in v) if (!(k in done)) print k "=" v[k] }' "$ENV_FILE" > "$ENV_FILE.baru"
cat "$ENV_FILE.baru" > "$ENV_FILE"

cd "$APP_DIR"
"$PHP_BIN" artisan config:cache >/dev/null
if "$PHP_BIN" artisan collab:tes-email "$email"; then
  "$PHP_BIN" artisan queue:restart >/dev/null
  echo "Email aktif. Cek kotak masuk $email (juga folder Spam)."
else
  cat "$ENV_FILE.lama" > "$ENV_FILE"
  "$PHP_BIN" artisan config:cache >/dev/null
  echo "Setelan email lama dikembalikan."
  exit 1
fi
