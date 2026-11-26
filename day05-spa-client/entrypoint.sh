#!/bin/sh
# Writes the public SPA settings (issuer: ORDERS_ISSUER if set, else OKTA_ISSUER), then serves /srv on :${PORT:-8085}.
set -e
cat > /srv/config.js <<CFG
window.LAB_CONFIG = {
  issuer:   "${ORDERS_ISSUER:-$OKTA_ISSUER}",
  clientId: "${SPA_CLIENT_ID}",
  apiBase:  "${SPA_API_BASE}",
  scopes:   "${SPA_SCOPES:-openid profile email orders:read offline_access}"
};
CFG
cat > /tmp/Caddyfile <<CADDY
:${PORT:-8085}
root * /srv
header Cache-Control "no-store"
file_server
CADDY
exec caddy run --config /tmp/Caddyfile --adapter caddyfile
