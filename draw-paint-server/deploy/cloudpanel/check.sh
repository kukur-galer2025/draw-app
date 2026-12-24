# Hanya membaca. Dijalankan deploy.sh di VPS, sesudah config.sh.
set -uo pipefail
bad=0
ok() { echo "  ok    $1"; }
no() { echo "  GAGAL $1"; bad=1; }

id "$SITE_USER" >/dev/null 2>&1 && ok "user situs $SITE_USER" || no "user situs $SITE_USER tidak ada"
[ -d "$APP_DIR" ] && ok "folder $APP_DIR" || no "folder $APP_DIR tidak ada"
for c in "$PHP_BIN" composer mysql mysqldump supervisorctl curl; do
  command -v "$c" >/dev/null && ok "$c" || no "$c tidak ada"
done
mods="$("$PHP_BIN" -m 2>/dev/null)"
for m in pdo_mysql mbstring curl dom fileinfo openssl tokenizer xml pcntl posix; do
  grep -qix "$m" <<<"$mods" || no "ekstensi PHP $m tidak ada"
done
free_mb="$(df -Pm /home | awk 'NR==2{print $4}')"
[ "$free_mb" -gt 2048 ] && ok "sisa disk ${free_mb} MB" || no "sisa disk hanya ${free_mb} MB"
ram_mb="$(awk '/MemAvailable/{print int($2/1024)}' /proc/meminfo)"
[ "$ram_mb" -gt 400 ] && ok "RAM tersedia ${ram_mb} MB" || no "RAM tersedia hanya ${ram_mb} MB"

# Port realtime harus kosong, atau sudah dipakai Reverb kita sendiri.
if ss -ltnH "sport = :$REVERB_PORT" | grep -q .; then
  if pgrep -u "$SITE_USER" -f 'artisan reverb:start' >/dev/null; then ok "port $REVERB_PORT dipakai Reverb Draw Paint"; else no "port $REVERB_PORT dipakai program lain"; fi
else ok "port $REVERB_PORT kosong"; fi

if [ "$(id -u)" = 0 ]; then
  command -v clpctl >/dev/null && ok "clpctl" || no "clpctl tidak ada (bukan CloudPanel?)"
  echo "  info  layanan supervisor yang ada (tidak disentuh):"
  supervisorctl status 2>/dev/null | awk '{print "          " $1, $2}' || true
elif [ ! -f "$DB_PASS_FILE" ]; then
  no "pemasangan pertama perlu dijalankan sebagai root"
fi
[ "$bad" = 0 ] && echo "  Semua syarat terpenuhi." || { echo "  Ada yang belum beres; tidak ada yang diubah."; exit 1; }
