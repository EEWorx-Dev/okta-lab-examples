#!/usr/bin/env bash
# Offline fallback for Labs 6.2-6.3 when no tunnel (ngrok / cloudflared / localtunnel) is allowed.
# Sends the same kinds of requests Okta sends to your local hook services, so you can test
# verification, the shared-secret check, de-duplication and the token-hook commands without Okta.
# The payloads are trimmed-down versions of Okta's documented formats, not captured from a live org.
#
#   export HOOK_SECRET='Basic ...'      # the same value the services were started with
#   tools/simulate-okta-hooks.sh events [user-login]   # event hook on :8082 (Lab 6.2)
#   tools/simulate-okta-hooks.sh token  [user-login]   # token inline hook on :8083 (Lab 6.3)
#   HOOK_URL=https://{px}-event-hook.okta-lab.eeworx.dev/okta/events tools/simulate-okta-hooks.sh events   # v1.6: through the public HTTPS name
set -euo pipefail
MODE=${1:-events}
LOGIN=${2:-${LAB_PREFIX:+$LAB_PREFIX-}hook.tester@example.com}
: "${HOOK_SECRET:?export HOOK_SECRET first (same value as the hook service)}"
NOW=$(date -u +%Y-%m-%dT%H:%M:%S.000Z)
UUID=$( (command -v uuidgen >/dev/null && uuidgen) || openssl rand -hex 16)

if [ "$MODE" = "events" ]; then
  URL=${HOOK_URL:-http://localhost:8082/okta/events}
  echo "1) one-time verification (GET with x-okta-verification-challenge)"
  curl -s -H "Authorization: $HOOK_SECRET" -H "x-okta-verification-challenge: lab-challenge-123" "$URL"; echo
  echo "2) wrong secret -> expect 401"
  curl -s -o /dev/null -w "%{http_code}\n" -H "Authorization: wrong" "$URL"
  BODY=$(cat <<JSON
{"eventType":"com.okta.event_hook","eventTypeVersion":"1.0","cloudEventsVersion":"0.1","source":"simulator",
 "eventId":"$UUID","eventTime":"$NOW","contentType":"application/json",
 "data":{"events":[{"uuid":"$UUID","published":"$NOW","eventType":"user.lifecycle.create",
   "displayMessage":"Create Okta user","outcome":{"result":"SUCCESS"},
   "target":[{"type":"User","alternateId":"$LOGIN","displayName":"Hook Tester"}]}]}}
JSON
)
  echo "3) event delivery (POST) -> expect 200 and a log line in the service"
  curl -s -o /dev/null -w "%{http_code}\n" -X POST -H "Authorization: $HOOK_SECRET" -H "Content-Type: application/json" -d "$BODY" "$URL"
  echo "4) same delivery again (at-least-once) -> the service should log 'duplicate ... ignored'"
  curl -s -o /dev/null -w "%{http_code}\n" -X POST -H "Authorization: $HOOK_SECRET" -H "Content-Type: application/json" -d "$BODY" "$URL"
elif [ "$MODE" = "token" ]; then
  URL=${HOOK_URL:-http://localhost:8083/okta/token}
  BODY=$(cat <<JSON
{"eventType":"com.okta.oauth2.tokens.transform","eventTime":"$NOW","eventId":"$UUID","source":"simulator",
 "data":{"context":{"user":{"profile":{"login":"$LOGIN"}}},
   "identity":{"claims":{"sub":"00usimulated","preferred_username":"$LOGIN"}},
   "access":{"claims":{"sub":"$LOGIN","scp":["openid","orders:read"]}}}}
JSON
)
  echo "1) wrong secret -> expect 401"
  curl -s -o /dev/null -w "%{http_code}\n" -X POST -H "Authorization: wrong" -H "Content-Type: application/json" -d "$BODY" "$URL"
  echo "2) token hook call -> expect commands that add customerTier"
  curl -s -X POST -H "Authorization: $HOOK_SECRET" -H "Content-Type: application/json" -d "$BODY" -w "  [%{http_code} in %{time_total}s]\n" "$URL"
else
  echo "usage: $0 events|token [user-login]"; exit 2
fi
