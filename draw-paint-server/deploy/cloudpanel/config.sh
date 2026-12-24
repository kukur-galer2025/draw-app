# Setelan deploy ke VPS CloudPanel yang juga dipakai situs lain.
DOMAIN="draw.amania.id"
SITE_USER="amania-draw"
SITE_HOME="/home/$SITE_USER"
APP_DIR="$SITE_HOME/htdocs/$DOMAIN"
INCOMING="$SITE_HOME/drawpaint-incoming"
PREVIOUS="$SITE_HOME/drawpaint-previous"
DB_NAME="drawpaint"
DB_PASS_FILE="$SITE_HOME/.drawpaint-db"
REVERB_PORT=6010 # 8080 dipakai CloudPanel
PHP_BIN="php8.4"
