#!/usr/bin/env bash
# Memasang atau memperbarui Prima-Notes. Jalankan di VPS sebagai user situs (bukan root):
#   bash ~/draw-app/draw-paint-server/deploy/cloudpanel/pasang.sh
# Tidak mengubah Nginx, firewall, PHP, Redis, atau situs lain.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
. "$HERE/config.sh"

if [ "$(id -un)" != "$SITE_USER" ]; then echo "Jalankan sebagai $SITE_USER, bukan $(id -un)."; exit 1; fi

# Pembaruan: ambil kode terbaru, lalu lanjut dengan skrip versi terbaru.
if [ "${1:-}" != "--lanjut" ]; then
  git -C "$HERE" pull --ff-only
  exec bash "$HERE/pasang.sh" --lanjut
fi

if [ ! -f "$DB_PASS_FILE" ]; then
  echo "Buat dulu database di CloudPanel (situs $DOMAIN, tab Databases): nama $DB_NAME, user $DB_NAME."
  read -rsp "Tempel password database lalu tekan Enter (tidak akan tampil): " pass; echo
  case "$pass" in ''|*[\'\\]*) echo "Password kosong atau berisi tanda ' atau \\. Buat password lain."; exit 1;; esac
  if ! MYSQL_PWD="$pass" mysql -h 127.0.0.1 -u "$DB_NAME" "$DB_NAME" -e 'SELECT 1' >/dev/null; then
    echo "Tidak bisa masuk ke database. Periksa nama database, user, dan password. Belum ada yang diubah."; exit 1
  fi
  (umask 077; printf '%s' "$pass" > "$DB_PASS_FILE")
fi

echo "> Memeriksa server"
cat "$HERE/config.sh" "$HERE/check.sh" | bash

rm -rf "$INCOMING"
mkdir -p "$INCOMING"
cp -a "$HERE/../../." "$INCOMING/"
bash "$INCOMING/deploy/cloudpanel/app.sh"
bash "$HERE/rilis.sh" || echo "> APK tidak diperbarui; situsnya tetap terpasang dengan benar."
