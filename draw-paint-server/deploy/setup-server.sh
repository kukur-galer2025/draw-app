#!/usr/bin/env bash
# One-time setup of a fresh Ubuntu 22.04/24.04 VPS (Hostinger KVM 2) for
# draw.amania.id. Run as root:  bash setup-server.sh you@example.com
# It is safe to run again; existing passwords and .env are kept.
set -euo pipefail

DOMAIN="draw.amania.id"
APP_DIR="/var/www/draw-paint-server"
EMAIL="${1:?Usage: bash setup-server.sh <email untuk sertifikat SSL>}"

export DEBIAN_FRONTEND=noninteractive
apt-get update
apt-get install -y software-properties-common curl unzip git ufw rsync
add-apt-repository -y ppa:ondrej/php
apt-get update
apt-get install -y nginx mysql-server redis-server supervisor certbot python3-certbot-nginx \
  php8.4-fpm php8.4-cli php8.4-mysql php8.4-redis php8.4-mbstring php8.4-xml php8.4-curl \
  php8.4-zip php8.4-intl php8.4-bcmath php8.4-gd php8.4-sqlite3 php8.4-opcache

if ! command -v composer >/dev/null; then
  curl -sS https://getcomposer.org/installer | php -- --install-dir=/usr/local/bin --filename=composer
fi

# PHP tuning: OPcache on, file cache off, sane limits.
cat > /etc/php/8.4/fpm/conf.d/99-drawpaint.ini <<'INI'
opcache.enable=1
opcache.memory_consumption=256
opcache.max_accelerated_files=20000
opcache.validate_timestamps=0
realpath_cache_size=4096K
upload_max_filesize=25M
post_max_size=26M
memory_limit=256M
expose_php=Off
INI
cp /etc/php/8.4/fpm/conf.d/99-drawpaint.ini /etc/php/8.4/cli/conf.d/99-drawpaint.ini
sed -i 's/^opcache.validate_timestamps=0/opcache.validate_timestamps=1/' /etc/php/8.4/cli/conf.d/99-drawpaint.ini

# PHP-FPM pool sized for 8 GB RAM.
sed -i 's/^pm = .*/pm = dynamic/; s/^pm.max_children = .*/pm.max_children = 40/; s/^pm.start_servers = .*/pm.start_servers = 8/; s/^pm.min_spare_servers = .*/pm.min_spare_servers = 4/; s/^pm.max_spare_servers = .*/pm.max_spare_servers = 12/' /etc/php/8.4/fpm/pool.d/www.conf

# More open files for websockets.
cat > /etc/security/limits.d/drawpaint.conf <<'LIM'
www-data soft nofile 20000
www-data hard nofile 20000
LIM
grep -q '^minfds' /etc/supervisor/supervisord.conf || sed -i 's/^\[supervisord\]/[supervisord]\nminfds=20000/' /etc/supervisor/supervisord.conf
sed -i 's/worker_connections [0-9]*/worker_connections 8192/' /etc/nginx/nginx.conf
grep -q 'worker_rlimit_nofile' /etc/nginx/nginx.conf || sed -i 's/^worker_processes.*/&\nworker_rlimit_nofile 20000;/' /etc/nginx/nginx.conf

# Database and user (password generated once, stored root-only).
mkdir -p /root/.drawpaint && chmod 700 /root/.drawpaint
if [ ! -f /root/.drawpaint/db_password ]; then
  openssl rand -hex 24 > /root/.drawpaint/db_password
  chmod 600 /root/.drawpaint/db_password
fi
DB_PASS="$(cat /root/.drawpaint/db_password)"
mysql <<SQL
CREATE DATABASE IF NOT EXISTS drawpaint CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE USER IF NOT EXISTS 'drawpaint'@'localhost' IDENTIFIED BY '${DB_PASS}';
ALTER USER 'drawpaint'@'localhost' IDENTIFIED BY '${DB_PASS}';
GRANT ALL PRIVILEGES ON drawpaint.* TO 'drawpaint'@'localhost';
FLUSH PRIVILEGES;
SQL

mkdir -p "$APP_DIR" /var/log/drawpaint /var/backups/drawpaint
chown -R www-data:www-data /var/log/drawpaint

# Firewall: SSH, HTTP, HTTPS only. Reverb (8080), MySQL and Redis stay private.
ufw allow OpenSSH
ufw allow 'Nginx Full'
ufw --force enable

echo
echo "Selesai menyiapkan server."
echo "Langkah berikutnya dari PC: bash deploy/deploy.sh root@IP-VPS"
echo "Lalu di VPS: certbot --nginx -d ${DOMAIN} -m ${EMAIL} --agree-tos --redirect -n"
