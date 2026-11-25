#!/usr/bin/env bash
# Checks every trainer hostname over HTTPS (certificate, /healthz, the URLs the apps generate).
# Usage: ./smoke-test.sh [LAB_DOMAIN]   UNCONNECTED_PX=ee: a prefix that has a certificate but no tunnel running (Traefik mode)
#     extra curl options via CURL_OPTS (e.g. "--cacert root.crt" for internal mode)
set -uo pipefail
D=${1:-${LAB_DOMAIN:-okta-lab.eeworx.dev}}; C=(curl -sS --max-time 15 ${CURL_OPTS:-}); fail=0
ok(){ printf '  %-4s %s\n' "$1" "$2"; [ "$1" = OK ] || [ "$1" = SKIP ] || fail=1; }; skipped=""
for h in saml oidc api spa event-hook token-hook; do
  out=$("${C[@]}" -o /dev/null -w '%{http_code} %{ssl_verify_result}' "https://$h.$D/healthz" 2>&1)
  if [[ $out == "200 0" ]]; then ok OK "https://$h.$D/healthz"
  elif [[ $out == "503 0" ]]; then ok SKIP "https://$h.$D/healthz -> TLS OK, app not started (trainer.env / COMPOSE_PROFILES=okta)"; skipped="$skipped $h"
  else ok FAIL "https://$h.$D/healthz -> $out"; fi
done
acs=$("${C[@]}" "https://saml.$D/" | grep -o "https://saml.$D/saml/acs" | head -1)
[ -n "$acs" ] && ok OK "SAML ACS shown as $acs" || ok FAIL "SAML ACS URL not https://saml.$D/saml/acs"
if [[ $skipped == *oidc* ]]; then ok SKIP "OIDC redirect_uri (oidc-client not started)"; else
ru=$("${C[@]}" -o /dev/null -w '%{redirect_url}' "https://oidc.$D/oauth2/authorization/okta" | tr '&' '\n' | sed -n 's/^redirect_uri=//p')
ru=$(printf '%b' "${ru//%/\\x}")
[ "$ru" = "https://oidc.$D/login/oauth2/code/okta" ] && ok OK "OIDC redirect_uri $ru" || ok FAIL "OIDC redirect_uri '$ru' (is trainer.env filled in?)"; fi
if [[ $skipped == *api* ]]; then ok SKIP "API without token (orders-api not started)"; else
code=$("${C[@]}" -o /dev/null -w '%{http_code}' "https://api.$D/api/orders"); [ "$code" = 401 ] && ok OK "API without token -> 401" || ok FAIL "API without token -> $code"; fi
code=$("${C[@]}" -o /dev/null -w '%{http_code}' "https://${UNCONNECTED_PX:-zz}-saml.$D/"); [ "$code" = 404 ] && ok OK "unconnected participant name -> 404 page from frps" || ok FAIL "unconnected participant name -> $code"
exit $fail
