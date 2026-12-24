#!/usr/bin/env bash
# Deploy dari PC (Git Bash) ke VPS CloudPanel lewat SSH key.
#   bash deploy/cloudpanel/deploy.sh root@IP --check     hanya memeriksa, tidak mengubah apa pun
#   bash deploy/cloudpanel/deploy.sh root@IP             pemasangan pertama (database + layanan realtime)
#   bash deploy/cloudpanel/deploy.sh amania-draw@IP      pembaruan kode berikutnya
set -euo pipefail

TARGET="${1:?Pakai: bash deploy/cloudpanel/deploy.sh user@IP [--check]}"
MODE="${2:-}"
cd "$(dirname "$0")/../.."
. deploy/cloudpanel/config.sh

if [ "$MODE" = "--check" ]; then
  cat deploy/cloudpanel/config.sh deploy/cloudpanel/check.sh | ssh "$TARGET" 'bash -s'
  exit
fi

echo "> Memeriksa server"
cat deploy/cloudpanel/config.sh deploy/cloudpanel/check.sh | ssh "$TARGET" 'bash -s'

echo "> Mengirim kode"
tar czf - \
  --exclude=./vendor --exclude=./node_modules --exclude=./.env --exclude=./.git --exclude=./tests \
  --exclude=./storage --exclude='./bootstrap/cache/*' --exclude='./database/*.sqlite*' \
  --exclude=./.phpunit.cache --exclude=./.phpunit.result.cache --exclude=./public/hot --exclude=./public/storage \
  . | ssh "$TARGET" "rm -rf '$INCOMING' && mkdir -p '$INCOMING' && tar xzf - --no-same-owner -C '$INCOMING'"

echo "> Memasang"
ssh "$TARGET" "bash '$INCOMING/deploy/cloudpanel/install.sh'"
