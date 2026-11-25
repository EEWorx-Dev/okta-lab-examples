#!/usr/bin/env bash
# Optional lab-only RSA keypair for AuthnRequest / LogoutRequest signing and assertion decryption.
# The basic lab does not need this: Okta accepts unsigned AuthnRequests, and /logout is local-only
# until SP_KEY_FILE and SP_CERT_FILE are set.
#
#   ./generate-sp-keypair.sh                 # writes ./sp-credentials/
#   ./generate-sp-keypair.sh /path/to/dir
#
# Then:
#   export SP_KEY_FILE=$DIR/sp-private-key.pem SP_CERT_FILE=$DIR/sp-certificate.pem
# Keep the private key off Git and off the lab pack zip. PKCS#8 (BEGIN PRIVATE KEY) as Spring expects.
set -euo pipefail
DIR=${1:-./sp-credentials}
mkdir -p "$DIR"
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$DIR/sp-private-key.pem"
openssl req -new -x509 -key "$DIR/sp-private-key.pem" -out "$DIR/sp-certificate.pem" \
  -days 3650 -sha256 -subj "/CN=okta-lab-saml-sp"
chmod 600 "$DIR/sp-private-key.pem"
cat <<TXT

Wrote:
  $DIR/sp-private-key.pem   (PKCS#8, mode 600 — do not commit)
  $DIR/sp-certificate.pem   (upload this in Okta if you enable signed requests / SLO)

  export SP_KEY_FILE=$DIR/sp-private-key.pem
  export SP_CERT_FILE=$DIR/sp-certificate.pem

In the Okta SAML app, set Single Logout URL to \$APP_BASE_URL/saml/slo and enable signed
requests if you want SAML Single Logout. Without these files, /logout only clears the app session.
TXT
