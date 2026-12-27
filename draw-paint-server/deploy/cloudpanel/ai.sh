#!/usr/bin/env bash
# Mengaktifkan fitur AI (ringkasan dan kartu hafalan). Jalankan sebagai user situs, sesudah pasang.sh:
#   bash ~/draw-app/draw-paint-server/deploy/cloudpanel/ai.sh           memasang atau mengganti kunci
#   bash ~/draw-app/draw-paint-server/deploy/cloudpanel/ai.sh --hapus   mematikan fiturnya (semua kunci dihapus)
# Satu kunci sudah cukup. Dipakai berurutan: Gemini dulu; kalau kuotanya habis atau sedang ramai, Groq, lalu OpenRouter.
# Kuncinya hanya disimpan di .env server, tidak pernah tampil di layar.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
. "$HERE/config.sh"
ENV_FILE="$APP_DIR/.env"

if [ "$(id -un)" != "$SITE_USER" ]; then echo "Jalankan sebagai $SITE_USER, bukan $(id -un)."; exit 1; fi
if ! grep -q "layanan" "$APP_DIR/app/Console/Commands/TestAi.php" 2>/dev/null; then echo "Jalankan pasang.sh versi terbaru dulu."; exit 1; fi

umask 077
trap 'rm -f "$ENV_FILE.lama" "$ENV_FILE.baru"' EXIT

# Isi satu baris .env tanpa menampilkan nilainya di daftar proses.
isi() {
  name="$1" value="$2" awk '
    { k=$0; sub(/=.*/, "", k); if (k == ENVIRON["name"]) { if (!done) print k "=" ENVIRON["value"]; done=1; next } print }
    END { if (!done) print ENVIRON["name"] "=" ENVIRON["value"] }' "$ENV_FILE" > "$ENV_FILE.baru"
  cat "$ENV_FILE.baru" > "$ENV_FILE"
}
muat() { (cd "$APP_DIR" && "$PHP_BIN" artisan config:cache >/dev/null); }

if [ "${1:-}" = "--hapus" ]; then
  for v in GEMINI_API_KEY GROQ_API_KEY OPENROUTER_API_KEY; do isi "$v" ""; done
  muat
  echo "Fitur AI dimatikan. Tombolnya hilang dari aplikasi."
  exit 0
fi

pasang() {
  local id="$1" var="$2" label="$3" url="$4" key
  echo
  echo "$label ($url)"
  read -rsp "Tempel kuncinya lalu Enter, tidak akan tampil. Enter saja = lewati: " key; echo
  key="$(printf '%s' "$key" | tr -d '[:space:]')"
  if [ -z "$key" ]; then echo "Dilewati."; return; fi
  if ! [[ "$key" =~ ^[A-Za-z0-9._-]{20,200}$ ]]; then echo "Itu bukan kunci yang utuh. $label tidak diubah."; return; fi
  cp -p "$ENV_FILE" "$ENV_FILE.lama"
  isi "$var" "$key"
  muat
  if (cd "$APP_DIR" && "$PHP_BIN" artisan collab:tes-ai "$id"); then
    echo "Kunci $label tersimpan."
  else
    cat "$ENV_FILE.lama" > "$ENV_FILE"
    muat
    echo "Setelan $label yang lama dikembalikan."
  fi
}

pasang gemini GEMINI_API_KEY "Google Gemini" "https://aistudio.google.com/apikey"
pasang groq GROQ_API_KEY "Groq" "https://console.groq.com/keys"
pasang openrouter OPENROUTER_API_KEY "OpenRouter" "https://openrouter.ai/settings/keys"

echo
if grep -qE '^(GEMINI|GROQ|OPENROUTER)_API_KEY=.+' "$ENV_FILE"; then
  echo "Fitur AI aktif. Tombolnya muncul begitu aplikasi dibuka lagi."
else
  echo "Belum ada kunci, jadi fitur AI belum aktif."
fi
