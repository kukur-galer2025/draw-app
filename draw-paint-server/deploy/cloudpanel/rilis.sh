#!/usr/bin/env bash
# Memasang APK terbaru untuk halaman /unduh dan pemberitahuan versi baru di aplikasi.
# Isinya diambil dari branch "release" di GitHub: draw-paint.apk dan release.json.
# Dijalankan pasang.sh. Kalau gagal, situs dan APK lama tetap jalan.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
. "$HERE/config.sh"
DIR="$APP_DIR/storage/app/release"
REPO="${1:-$HERE}"

if ! git -C "$REPO" fetch --quiet --depth 1 origin release 2>/dev/null; then
  echo "> APK: belum ada branch release, dilewati"; exit 0
fi
mkdir -p "$DIR"
tmp="$(mktemp -d "$DIR/.baru.XXXXXX")"
trap 'rm -rf "$tmp"' EXIT
git -C "$REPO" show FETCH_HEAD:draw-paint.apk > "$tmp/draw-paint.apk"
git -C "$REPO" show FETCH_HEAD:release.json > "$tmp/release.json"
version="$("$PHP_BIN" -r '
  $i = json_decode(file_get_contents($argv[1]."/release.json"), true);
  $apk = $argv[1]."/draw-paint.apk";
  if (! is_int($i["version_code"] ?? null) || filesize($apk) !== ($i["size"] ?? null) || hash_file("sha256", $apk) !== ($i["sha256"] ?? null)) { exit(1); }
  echo $i["version_name"];' "$tmp")" || { echo "> APK: file di branch release tidak cocok dengan release.json, dilewati"; exit 1; }
mv -f "$tmp/draw-paint.apk" "$DIR/draw-paint.apk"
mv -f "$tmp/release.json" "$DIR/release.json"
echo "> APK terpasang: versi $version"
