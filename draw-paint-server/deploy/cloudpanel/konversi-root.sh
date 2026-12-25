#!/usr/bin/env bash
# Sekali saja, sebagai root, sesudah pasang.sh: mengaktifkan impor PowerPoint dan Word.
# Memasang LibreOffice (sekitar 500 MB) dan satu layanan yang hanya hidup saat ada dokumen.
# Tidak mengubah Nginx, PHP, firewall, atau situs lain. Mematikan lagi: konversi-root.sh --hapus
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
. "$HERE/config.sh"
SOCK=/run/drawpaint-konversi.sock
LIB=/usr/local/lib/drawpaint-konversi

if [ "$(id -u)" != 0 ]; then echo "Jalankan sebagai root."; exit 1; fi
if [ ! -f "$APP_DIR/app/Console/Commands/TestConversion.php" ]; then echo "Jalankan pasang.sh versi terbaru sebagai $SITE_USER dulu."; exit 1; fi
sebagai_situs() { (cd "$APP_DIR" && runuser -u "$SITE_USER" -- "$PHP_BIN" artisan "$@"); }
# Isi satu baris .env tanpa mengubah pemilik dan izinnya.
atur_env() {
  local baru; baru="$(mktemp)"
  grep -v '^COLLAB_CONVERT_ADDRESS=' "$APP_DIR/.env" > "$baru"
  printf 'COLLAB_CONVERT_ADDRESS=%s\n' "$1" >> "$baru"
  cat "$baru" > "$APP_DIR/.env"
  rm -f "$baru"
  sebagai_situs config:cache >/dev/null
  sebagai_situs queue:restart >/dev/null
}

if [ "${1:-}" = "--hapus" ]; then
  atur_env ""
  systemctl disable --now drawpaint-konversi.socket 2>/dev/null || true
  rm -rf "$LIB" /etc/systemd/system/drawpaint-konversi.socket "/etc/systemd/system/drawpaint-konversi@.service"
  systemctl daemon-reload
  echo "Impor PowerPoint dan Word dimatikan. LibreOffice tetap terpasang."
  exit 0
fi

free_mb="$(df -Pm / | awk 'NR==2{print $4}')"
if [ "$free_mb" -lt 3000 ]; then echo "Sisa disk hanya ${free_mb} MB, perlu 3000 MB."; exit 1; fi

echo "> Memasang LibreOffice"
export DEBIAN_FRONTEND=noninteractive NEEDRESTART_MODE=l
apt-get update -q
apt-get install -y -q --no-install-recommends --no-upgrade \
  libreoffice-impress libreoffice-writer libreoffice-math \
  fonts-crosextra-carlito fonts-crosextra-caladea fonts-liberation fonts-dejavu-core

echo "> Memasang layanan konversi"
install -d -m 755 "$LIB"
install -m 755 "$HERE/konversi/ubah.sh" "$LIB/ubah.sh"
sed "s#@USER@#$SITE_USER#g" "$HERE/konversi/drawpaint-konversi.socket" > /etc/systemd/system/drawpaint-konversi.socket
install -m 644 "$HERE/konversi/drawpaint-konversi@.service" "/etc/systemd/system/drawpaint-konversi@.service"
systemctl daemon-reload
systemctl enable drawpaint-konversi.socket
systemctl restart drawpaint-konversi.socket

echo "> Mencoba satu dokumen"
if ! sebagai_situs collab:tes-konversi "unix://$SOCK"; then
  echo "Belum berhasil, jadi fiturnya belum dinyalakan. Situsnya tetap jalan seperti biasa. Pesan layanan:"
  journalctl --no-pager -n 30 -u 'drawpaint-konversi@*' || true
  exit 1
fi
atur_env "unix://$SOCK"
echo "> Impor PowerPoint dan Word aktif."
