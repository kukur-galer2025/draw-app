#!/usr/bin/env bash
# Deploy from your PC to the VPS over SSH (key login required).
#   bash deploy/deploy.sh root@IP-VPS
set -euo pipefail

TARGET="${1:?Usage: bash deploy/deploy.sh root@IP-VPS}"
APP_DIR="/var/www/draw-paint-server"
cd "$(dirname "$0")/.."

echo "> Mengemas kode"
tar czf - \
  --exclude=./vendor --exclude=./node_modules --exclude=./.env --exclude=./.git \
  --exclude=./storage/logs/* --exclude=./storage/app/* --exclude=./storage/framework/cache/* \
  --exclude=./storage/framework/sessions/* --exclude=./storage/framework/views/* \
  --exclude=./database/database.sqlite --exclude=./tests --exclude=./.phpunit.cache \
  . | ssh "$TARGET" "mkdir -p $APP_DIR.incoming && tar xzf - -C $APP_DIR.incoming"

echo "> Memasang di server"
ssh "$TARGET" APP_DIR="$APP_DIR" 'bash -s' <<'REMOTE'
set -euo pipefail
rsync -a --delete \
  --exclude=.env --exclude=storage/app --exclude=storage/logs --exclude=storage/framework/sessions \
  "$APP_DIR.incoming/" "$APP_DIR/"
rm -rf "$APP_DIR.incoming"
cd "$APP_DIR"
mkdir -p storage/app/private storage/logs storage/framework/{cache,sessions,views} bootstrap/cache

if [ ! -f .env ]; then
  cp deploy/env.production.example .env
  sed -i "s/^DB_PASSWORD=.*/DB_PASSWORD=$(cat /root/.drawpaint/db_password)/" .env
  sed -i "s/^REVERB_APP_ID=.*/REVERB_APP_ID=$(shuf -i 100000-999999 -n 1)/" .env
  sed -i "s/^REVERB_APP_KEY=.*/REVERB_APP_KEY=$(openssl rand -hex 10)/" .env
  sed -i "s/^REVERB_APP_SECRET=.*/REVERB_APP_SECRET=$(openssl rand -hex 20)/" .env
  NEW_ENV=1
fi

COMPOSER_ALLOW_SUPERUSER=1 composer install --no-dev --optimize-autoloader --no-interaction --no-progress
[ "${NEW_ENV:-0}" = 1 ] && php artisan key:generate --force

chown -R www-data:www-data storage bootstrap/cache
chmod 640 .env && chown root:www-data .env

php artisan down --retry=5 || true
php artisan migrate --force
php artisan optimize
php artisan up

cp deploy/nginx/draw.amania.id.conf /etc/nginx/sites-available/draw.amania.id
# Keep the TLS block certbot added, if any.
if ! grep -q ssl_certificate /etc/nginx/sites-enabled/draw.amania.id 2>/dev/null; then
  ln -sf /etc/nginx/sites-available/draw.amania.id /etc/nginx/sites-enabled/draw.amania.id
fi
rm -f /etc/nginx/sites-enabled/default
nginx -t && systemctl reload nginx

cp deploy/supervisor/drawpaint.conf /etc/supervisor/conf.d/drawpaint.conf
supervisorctl reread && supervisorctl update
supervisorctl restart drawpaint-reverb 'drawpaint-queue:*'
systemctl reload php8.4-fpm

( crontab -l 2>/dev/null | grep -v 'draw-paint-server' ; \
  echo "* * * * * cd $APP_DIR && sudo -u www-data php artisan schedule:run >> /dev/null 2>&1" ; \
  echo "30 2 * * * bash $APP_DIR/deploy/backup.sh >> /var/log/drawpaint/backup.log 2>&1" ) | crontab -

echo "Deploy selesai: $(php artisan --version)"
curl -s -o /dev/null -w "health: %{http_code}\n" -H "Host: draw.amania.id" http://127.0.0.1/api/v1/health || true
REMOTE
