#!/usr/bin/env bash
# Cadangan harian: database + file unggahan, disimpan 7 hari. Salin juga ke luar server.
set -euo pipefail
. "$(cd "$(dirname "$0")" && pwd)/config.sh"
umask 077
OUT="$SITE_HOME/drawpaint-backups"
STAMP="$(date +%Y%m%d-%H%M)"
mkdir -p "$OUT"
MYSQL_PWD="$(cat "$DB_PASS_FILE")" mysqldump -h 127.0.0.1 -u "$DB_NAME" --single-transaction --quick --no-tablespaces "$DB_NAME" | gzip > "$OUT/db-$STAMP.sql.gz"
tar czf "$OUT/files-$STAMP.tar.gz" -C "$APP_DIR/storage/app" .
find "$OUT" -type f -mtime +7 -delete
echo "$(date -Is) ok db-$STAMP.sql.gz files-$STAMP.tar.gz"
