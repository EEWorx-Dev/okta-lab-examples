#!/usr/bin/env bash
# Local HTTPS fallback (no tunnel, no public DNS): a mkcert certificate for localhost that your browser trusts.
# Use it when the lab tunnel is blocked. Okta accepts https://localhost:<port> ACS/redirect URIs because the
# browser, not Okta, calls them. Hooks (Day 6) can't use this: Okta can't reach your laptop.
#
#   ./https-local.sh            # creates ~/.okta-lab/tls/localhost.pem + localhost-key.pem, prints the env to export
# Requires mkcert (https://github.com/FiloSottile/mkcert): brew install mkcert | choco install mkcert | apt install mkcert
set -euo pipefail
command -v mkcert >/dev/null || { echo "Install mkcert first (brew/choco/apt install mkcert)." >&2; exit 1; }
DIR=${OKTA_LAB_HOME:-$HOME/.okta-lab}/tls; mkdir -p "$DIR"
mkcert -install                                    # adds mkcert's local CA to your OS/browser trust store (once)
mkcert -cert-file "$DIR/localhost.pem" -key-file "$DIR/localhost-key.pem" localhost 127.0.0.1 ::1
chmod 600 "$DIR/localhost-key.pem"
cat <<TXT

Certificate: $DIR/localhost.pem   Key: $DIR/localhost-key.pem (keep it on this laptop)

Node apps (SAML SP 8084, hooks 8082/8083) - same ports, now https:
  export TLS_CERT_FILE=$DIR/localhost.pem TLS_KEY_FILE=$DIR/localhost-key.pem
  unset APP_BASE_URL                     # the apps then use https://localhost:<port>

Spring Boot apps (web app 8080, orders API 8081, optional Spring SAML SP 8084):
  export SERVER_SSL_CERTIFICATE=file:$DIR/localhost.pem SERVER_SSL_CERTIFICATE_PRIVATE_KEY=file:$DIR/localhost-key.pem
  unset APP_BASE_URL
  # Do not also set TLS_CERT_FILE for the Node SAML SP — only one process can bind 8084.

Okta values for this mode:
  SAML ACS        https://localhost:8084/saml/acs      Audience https://localhost:8084/saml/metadata
  Redirect URI    https://localhost:8080/login/oauth2/code/okta   Sign-out https://localhost:8080
TXT
