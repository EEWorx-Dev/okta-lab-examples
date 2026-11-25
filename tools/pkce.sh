#!/usr/bin/env bash
# Day 5 / Day 7: generate PKCE values and an /authorize URL (bash + openssl; Git Bash works on Windows).
#   source ./pkce.sh {issuer} {clientId} {redirectUri} "{scopes}"
#   e.g. source ./pkce.sh https://{yourOktaDomain}/oauth2/default 0oa... http://localhost:8765/callback "openid profile email offline_access"
ISSUER="$1"; CLIENT_ID="$2"; REDIRECT_URI="$3"; SCOPES="${4:-openid profile email}"
b64url() { openssl base64 -A | tr '+/' '-_' | tr -d '='; }
export CODE_VERIFIER=$(openssl rand 48 | b64url)                      # 64 chars, within the 43-128 range
export CODE_CHALLENGE=$(printf '%s' "$CODE_VERIFIER" | openssl dgst -sha256 -binary | b64url)
export STATE=$(openssl rand 16 | b64url)
export NONCE=$(openssl rand 16 | b64url)
enc() { python3 -c 'import sys,urllib.parse;print(urllib.parse.quote(sys.argv[1],safe=""))' "$1"; }
export AUTHORIZE_URL="${ISSUER}/v1/authorize?client_id=${CLIENT_ID}&response_type=code&response_mode=query&scope=$(enc "$SCOPES")&redirect_uri=$(enc "$REDIRECT_URI")&state=${STATE}&nonce=${NONCE}&code_challenge=${CODE_CHALLENGE}&code_challenge_method=S256"
echo "CODE_VERIFIER=$CODE_VERIFIER"
echo "STATE=$STATE"
echo "Open in a browser:"; echo "$AUTHORIZE_URL"
