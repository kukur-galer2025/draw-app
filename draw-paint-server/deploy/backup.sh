#!/usr/bin/env bash
# Daily backup: database dump + uploaded files. Keeps 14 days.
# Copy /var/backups/drawpaint off the server too (e.g. rclone to Google Drive).
set -euo pipefail

APP_DIR="/var/www/draw-paint-server"
OUT="/var/backups/drawpaint"
STAMP="$(date +%Y%m%d-%H%M)"
mkdir -p "$OUT"

DB_PASS="$(grep '^DB_PASSWORD=' "$APP_DIR/.env" | cut -d= -f2-)"
MYSQL_PWD="$DB_PASS" mysqldump -u drawpaint --single-transaction --quick --routines drawpaint | gzip > "$OUT/db-$STAMP.sql.gz"
tar czf "$OUT/files-$STAMP.tar.gz" -C "$APP_DIR/storage/app" .

find "$OUT" -type f -mtime +14 -delete
echo "$(date -Is) backup ok: db-$STAMP.sql.gz files-$STAMP.tar.gz"
