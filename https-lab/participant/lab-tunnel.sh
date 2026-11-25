#!/usr/bin/env bash
# Okta IAM training: publish the lab apps on YOUR laptop at https://{px}-<app>.okta-lab.eeworx.dev
# through the class relay (frp over WebSocket on port 443; HTTPS is terminated by the trainer's Caddy).
#
#   export PX=jd                      # your prefix without the dash
#   export FRP_TOKEN=...              # class tunnel token from the trainer (private channel; never commit it)
#   ./lab-tunnel.sh                   # all five apps        or:  ./lab-tunnel.sh saml oidc
#   ./lab-tunnel.sh --urls            # only print the Okta values for your prefix
#
# Apps and local ports: saml 8084, oidc 8080, api 8081, events 8082, token 8083, spa 8085 (v1.7, opt-in: ./lab-tunnel.sh api spa).
# Works on macOS, Linux and Windows (Git Bash). Downloads frpc once to ~/.okta-lab/bin (checksum-verified).
set -euo pipefail
LAB_DOMAIN=${LAB_DOMAIN:-okta-lab.eeworx.dev}
FRP_SERVER=${FRP_SERVER:-frp.$LAB_DOMAIN}
FRP_VERSION=0.72.0
PX=${PX:-}; PX=${PX%-}; PX=$(printf '%s' "$PX" | tr '[:upper:]' '[:lower:]')
[[ $PX =~ ^[a-z0-9]{1,12}$ ]] || { echo "Set PX to your prefix without the dash, e.g. export PX=jd" >&2; exit 1; }
[[ $PX != frp ]] || { echo "PX 'frp' is reserved (relay endpoint)." >&2; exit 1; }

# (no associative arrays: macOS ships bash 3.2)
port_of(){ case $1 in saml) echo 8084;; oidc) echo 8080;; api) echo 8081;; events) echo 8082;; token) echo 8083;; spa) echo 8085;; *) echo "";; esac; }
host_of(){ case $1 in saml) echo saml;; oidc) echo oidc;; api) echo api;; events) echo event-hook;; token) echo token-hook;; spa) echo spa;; esac; }
url(){ echo "https://$PX-$(host_of "$1").$LAB_DOMAIN"; }

print_urls() {
  cat <<TXT
Your lab URLs ($PX) and the values to put in Okta:
  SAML SP     $(url saml)       local :8084
    Single sign-on URL (ACS) ....... $(url saml)/saml/acs
    Audience URI (SP Entity ID) .... $(url saml)/saml/metadata
  OIDC client $(url oidc)       local :8080
    Sign-in redirect URI ........... $(url oidc)/login/oauth2/code/okta
    Sign-out redirect URI .......... $(url oidc)
  Orders API  $(url api)/api/orders   local :8081
  Event hook  $(url events)/okta/events   local :8082
  Token hook  $(url token)/okta/token   local :8083
  Orders SPA  $(url spa)/   local :8085 (opt-in; Okta SPA redirect URI $(url spa)/, trusted origin $(url spa))
Start each app with its APP_BASE_URL, e.g.:
  export APP_BASE_URL=$(url saml)    # in the day01-saml-sp terminal
TXT
}
if [[ ${1:-} == --urls ]]; then print_urls; exit 0; fi
[[ -n ${FRP_TOKEN:-} ]] || { echo "Set FRP_TOKEN (the class tunnel token from your trainer)." >&2; exit 1; }

if [[ $# -gt 0 ]]; then apps=("$@"); else apps=(saml oidc api events token); fi
for a in "${apps[@]}"; do [[ -n $(port_of "$a") ]] || { echo "Unknown app '$a' (saml oidc api events token spa)" >&2; exit 1; }; done

# --- frpc binary ------------------------------------------------------------------------------------
BIN_DIR=${OKTA_LAB_HOME:-$HOME/.okta-lab}/bin; mkdir -p "$BIN_DIR"
FRPC=$(command -v frpc || true); [[ -x $BIN_DIR/frpc || -x $BIN_DIR/frpc.exe ]] && FRPC=$(ls "$BIN_DIR"/frpc* | head -1)
if [[ -z $FRPC ]]; then
  case "$(uname -s)-$(uname -m)" in
    Darwin-arm64)            pkg=darwin_arm64;  sum=6e8576c5b6b9914a86850f6ff4fb81c5a09e706f91f70f64d5f398558bdc9db8 ;;
    Darwin-x86_64)           pkg=darwin_amd64;  sum=60439dc6bf794c4182a1a4cac147d642f839d55201607208979eb23aecd09be9 ;;
    Linux-x86_64)            pkg=linux_amd64;   sum=daf719b32ca2778770bb92955e231a07414d754378b9af328aa2642862479804 ;;
    Linux-aarch64)           pkg=linux_arm64;   sum=02180b857480302fd934e9ddbd50fe2f73229f99062f88756abc6de9df5e95cf ;;
    MINGW*-x86_64|MSYS*-x86_64|CYGWIN*-x86_64) pkg=windows_amd64; sum=5197c1b69564089cdc229fc1260a0e25db1e722b1b7db45fe1542c3c43edf9ae ;;
    *) echo "No frpc build for $(uname -s)-$(uname -m); install frp $FRP_VERSION and put frpc on PATH." >&2; exit 1 ;;
  esac
  ext=tar.gz; [[ $pkg == windows_* ]] && ext=zip
  tmp=$(mktemp -d); f="$tmp/frp.$ext"
  echo "Downloading frpc $FRP_VERSION ($pkg)..."
  curl -fsSL -o "$f" "https://github.com/fatedier/frp/releases/download/v$FRP_VERSION/frp_${FRP_VERSION}_${pkg}.$ext"
  got=$( (sha256sum "$f" 2>/dev/null || shasum -a 256 "$f") | cut -d' ' -f1)
  [[ $got == "$sum" ]] || { echo "Checksum mismatch for frpc download; aborting." >&2; exit 1; }
  if [[ $ext == zip ]]; then unzip -q "$f" -d "$tmp"; cp "$tmp"/frp_*/frpc.exe "$BIN_DIR/"; FRPC=$BIN_DIR/frpc.exe
  else tar -xzf "$f" -C "$tmp"; cp "$tmp"/frp_*/frpc "$BIN_DIR/"; chmod +x "$BIN_DIR/frpc"; FRPC=$BIN_DIR/frpc; fi
  rm -rf "$tmp"
fi

# --- verify the relay's certificate (frpc skips verification unless it gets a CA file) ---------------
if [[ -z ${FRP_CA_FILE:-} ]]; then
  for f in /etc/ssl/cert.pem /etc/ssl/certs/ca-certificates.crt /etc/pki/tls/certs/ca-bundle.crt \
           /mingw64/ssl/certs/ca-bundle.crt /usr/ssl/certs/ca-bundle.crt /opt/homebrew/etc/ca-certificates/cert.pem; do
    [[ -s $f ]] && { FRP_CA_FILE=$f; break; }
  done
fi
[[ -n ${FRP_CA_FILE:-} ]] || echo "WARNING: no CA bundle found; frpc will not verify the relay certificate (set FRP_CA_FILE)." >&2

# --- frpc config (the token stays in the environment, not in the file) -------------------------------
CONF=${OKTA_LAB_HOME:-$HOME/.okta-lab}/frpc-$PX.toml
{
  echo "# generated by lab-tunnel.sh for $PX"
  echo "serverAddr = \"$FRP_SERVER\""
  echo "serverPort = ${FRP_PORT:-443}"
  echo "auth.method = \"token\""
  echo 'auth.token = "{{ .Envs.FRP_TOKEN }}"'
  echo "transport.protocol = \"${FRP_PROTOCOL:-wss}\""
  [[ -n ${FRP_CA_FILE:-} ]] && echo "transport.tls.trustedCaFile = \"$FRP_CA_FILE\""
  echo 'log.level = "info"'
  for a in "${apps[@]}"; do
    # frps does not pass Caddy's X-Forwarded-Proto on, so set it here: apps then build https:// URLs
    # even without APP_BASE_URL.
    printf '\n[[proxies]]\nname = "%s-%s"\ntype = "http"\nlocalIP = "127.0.0.1"\nlocalPort = %s\nsubdomain = "%s-%s"\nrequestHeaders.set.x-forwarded-proto = "https"\n' \
      "$PX" "$(host_of "$a")" "$(port_of "$a")" "$PX" "$(host_of "$a")"
  done
} > "$CONF"

print_urls
echo
echo "Tunnel up for: ${apps[*]}  (Ctrl+C to stop). If an app isn't running yet, its URL shows a 'not connected' page until you start it."
exec "$FRPC" -c "$CONF"
