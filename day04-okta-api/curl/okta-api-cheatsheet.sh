#!/usr/bin/env bash
# Okta Management API cheat sheet (Day 4). Same calls as the Postman collection, in curl + jq.
#
#   export OKTA_DOMAIN=https://{yourOktaDomain}
#   export OKTA_API_TOKEN=...            # SSWS token          (AUTH=ssws, default)
#   # or: export OKTA_TOKEN=$(node ../../day04-oauth-service-app/get-token.mjs) AUTH=bearer   (OAuth for Okta)
#   export PX=jd                         # your prefix
#
#   ./okta-api-cheatsheet.sh                 list the sections
#   ./okta-api-cheatsheet.sh users-read      run one section
#   source okta-api-cheatsheet.sh            just load the okta() helper into your shell
#
# Writes are limited to: a STAGED user (created and deleted in the same section), a temporary group,
# and an INACTIVE group rule, all prefixed with $PX-. Nothing is ever activated (the trial org is at its
# active-user cap). Never paste tokens into chat or commit them.
[[ "${BASH_SOURCE[0]}" == "$0" ]] && set -uo pipefail   # only when executed, not when sourced
: "${OKTA_DOMAIN:?export OKTA_DOMAIN=https://{yourOktaDomain}}"
PX="${PX:-wkshp}"
AUTH="${AUTH:-ssws}"

# okta METHOD PATH [curl args...]   -> body on stdout. Header lines (Link, X-Rate-Limit-*) go to stderr if HDR=1
okta() {
  local m=$1 p=$2; shift 2
  local auth
  if [ "$AUTH" = bearer ]; then auth="Authorization: Bearer ${OKTA_TOKEN:?export OKTA_TOKEN (access token)}"
  else auth="Authorization: SSWS ${OKTA_API_TOKEN:?export OKTA_API_TOKEN}"; fi
  local url="$p"; [[ "$p" == http* ]] || url="$OKTA_DOMAIN$p"
  if [ "${HDR:-0}" = 1 ]; then
    curl -sS -X "$m" -H "$auth" -H "Accept: application/json" -H "Content-Type: application/json" -D /dev/stderr "$url" "$@" \
      2> >(grep -iE '^(link|x-rate-limit)' >&2)
  else
    curl -sS -X "$m" -H "$auth" -H "Accept: application/json" -H "Content-Type: application/json" "$url" "$@"
  fi
}
# GET with query params that need URL-encoding:  oktaq /api/v1/users search='profile.login sw "jd-"' limit=5
oktaq() { local p=$1; shift; local a=(); for kv in "$@"; do a+=(--data-urlencode "$kv"); done; okta GET "$p" -G "${a[@]}"; }
say() { printf '\n\033[1m## %s\033[0m\n' "$*"; }

# ---------------------------------------------------------------------------------------------------------
whoami() {
  say "users/me (SSWS: the admin who created the token)"
  okta GET /api/v1/users/me | jq '{id, status, login: .profile.login}'
  say "org authorization server metadata: token endpoint + okta.* scopes (no auth)"
  curl -s "$OKTA_DOMAIN/.well-known/oauth-authorization-server" | jq '{token_endpoint, okta_users_scopes: [.scopes_supported[] | select(startswith("okta.users"))]}'
}

oauth_token() {
  say "OAuth for Okta: client credentials + private_key_jwt (needs the service app from Lab 4.1)"
  echo 'export OKTA_CLIENT_ID=... OKTA_KEY_ID=... OKTA_PRIVATE_KEY_FILE=./private-key.pem'
  echo 'export OKTA_SCOPES="okta.users.read okta.groups.read okta.logs.read"'
  echo 'export OKTA_TOKEN=$(node ../../day04-oauth-service-app/get-token.mjs) AUTH=bearer'
  echo '# the raw token request get-token.mjs makes:'
  echo 'curl -s "$OKTA_DOMAIN/oauth2/v1/token" -d grant_type=client_credentials -d "scope=$OKTA_SCOPES" \'
  echo '  -d client_assertion_type=urn:ietf:params:oauth:client-assertion-type:jwt-bearer -d "client_assertion=$SIGNED_JWT"'
}

users_read() {
  say "list (limit=5)";                      okta GET "/api/v1/users?limit=5" | jq -r '.[] | "\(.status)\t\(.profile.login)"'
  say "search: my prefix";                   oktaq /api/v1/users search="profile.login sw \"$PX-\"" limit=20 | jq -r '.[] | "\(.status)\t\(.profile.login)"'
  say "search: ACTIVE, newest first";        oktaq /api/v1/users search='status eq "ACTIVE"' sortBy=created sortOrder=desc limit=5 | jq -r '.[].profile.login'
  say "filter: status eq STAGED";            oktaq /api/v1/users filter='status eq "STAGED"' limit=5 | jq -r '.[].profile.login'
  local since; since=$(date -u -d '-7 days' +%Y-%m-%dT%H:%M:%S.000Z 2>/dev/null || date -u -v-7d +%Y-%m-%dT%H:%M:%S.000Z)
  say "filter: lastUpdated gt $since";       oktaq /api/v1/users filter="lastUpdated gt \"$since\"" limit=5 | jq -r '.[].profile.login'
  say "q: prefix match";                     oktaq /api/v1/users q="$PX" limit=5 | jq -r '.[].profile.login'
}

user_lifecycle() {
  local login="$PX-api.learner.$(date +%s)@example.com" id
  say "create STAGED (activate=false): $login"
  local res
  res=$(okta POST "/api/v1/users?activate=false" -d "{\"profile\":{\"firstName\":\"Api\",\"lastName\":\"Learner\",\"email\":\"$login\",\"login\":\"$login\",\"costCenter\":\"ENG\"}}")
  echo "$res" | jq -c '{id, status, links: (._links|keys)}'
  id=$(echo "$res" | jq -r .id)
  sleep 1
  say "get by id / by login"
  okta GET "/api/v1/users/$id" | jq -c '{id, status}'
  okta GET "/api/v1/users/$(jq -rn --arg l "$login" '$l|@uri')" | jq -c '{id, login: .profile.login}'
  say "partial update (POST)"
  okta POST "/api/v1/users/$id" -d '{"profile":{"title":"API lab user"}}' | jq -c '{title: .profile.title, firstName: .profile.firstName}'
  say "user's groups"
  okta GET "/api/v1/users/$id/groups" | jq -r '.[].profile.name'
  say "clean-up: deactivate (-> DEPROVISIONED) then delete"
  okta POST "/api/v1/users/$id/lifecycle/deactivate" -o /dev/null -w "deactivate: %{http_code}\n"
  okta DELETE "/api/v1/users/$id" -o /dev/null -w "delete:     %{http_code}\n"
  say "verify: 404 E0000007"
  okta GET "/api/v1/users/$id" | jq -c '{errorCode, errorSummary}'
}

groups() {
  local name="$PX-api-group-$(date +%s)" gid uid rid login="$PX-group.member.$(date +%s)@example.com"
  say "create group $name"
  gid=$(okta POST /api/v1/groups -d "{\"profile\":{\"name\":\"$name\",\"description\":\"Day 4 API lab (temporary)\"}}" | jq -r .id); echo "$gid"
  say "find by q / search"
  oktaq /api/v1/groups q="$name" | jq -r '.[] | "\(.id)\t\(.profile.name)"'
  oktaq /api/v1/groups search="type eq \"OKTA_GROUP\" and profile.name sw \"$PX-\"" | jq -r '.[] | "\(.id)\t\(.profile.name)"'
  say "STAGED helper user + add member (PUT 204)"
  uid=$(okta POST "/api/v1/users?activate=false" -d "{\"profile\":{\"firstName\":\"Group\",\"lastName\":\"Member\",\"email\":\"$login\",\"login\":\"$login\"}}" | jq -r .id); echo "$uid"
  okta PUT "/api/v1/groups/$gid/users/$uid" -o /dev/null -w "%{http_code}\n"
  say "list members (eventually consistent: may need a second)"
  sleep 2; okta GET "/api/v1/groups/$gid/users" | jq -r '.[].profile.login'
  say "remove member (DELETE 204)"
  okta DELETE "/api/v1/groups/$gid/users/$uid" -o /dev/null -w "%{http_code}\n"
  say "group rules: list, create (INACTIVE, never activate here), delete (202)"
  okta GET "/api/v1/groups/rules?limit=50" | jq -r '.[] | "\(.status)\t\(.name)\t\(.conditions.expression.value)"'
  rid=$(okta POST /api/v1/groups/rules -d "{\"type\":\"group_rule\",\"name\":\"$PX-api-rule-$(date +%s)\",\"conditions\":{\"expression\":{\"type\":\"urn:okta:expression:1.0\",\"value\":\"String.startsWith(user.login, \\\"$PX-api.learner\\\")\"}},\"actions\":{\"assignUserToGroups\":{\"groupIds\":[\"$gid\"]}}}" | jq -r '.id + " " + .status')
  echo "rule: $rid"
  okta DELETE "/api/v1/groups/rules/${rid%% *}" -o /dev/null -w "%{http_code}\n"
  say "clean-up: helper user, group"
  okta POST "/api/v1/users/$uid/lifecycle/deactivate" -o /dev/null -w "deactivate %{http_code}\n"
  okta DELETE "/api/v1/users/$uid" -o /dev/null -w "delete user %{http_code}\n"
  okta DELETE "/api/v1/groups/$gid" -o /dev/null -w "delete group %{http_code}\n"
}

apps() {
  local app="${APP_ID:-}"
  say "ACTIVE apps"
  oktaq /api/v1/apps filter='status eq "ACTIVE"' limit=20 | jq -r '.[] | "\(.id)\t\(.signOnMode)\t\(.label)"'
  [ -z "$app" ] && app=$(oktaq /api/v1/apps q="$PX" limit=20 | jq -r '[.[] | select(.name=="oidc_client")][0].id // empty')
  [ -z "$app" ] && { echo "set APP_ID=<your app id> and re-run"; return; }
  say "app $app"
  okta GET "/api/v1/apps/$app" | jq '{label, signOnMode, client_id: .credentials.oauthClient.client_id, grant_types: .settings.oauthClient.grant_types}'
  say "group assignments";  okta GET "/api/v1/apps/$app/groups" | jq -c '.[] | {id, priority}'
  say "app users";          okta GET "/api/v1/apps/$app/users?limit=20" | jq -c '.[] | {id, scope, status}'
  say "app user schema (custom attributes)"; okta GET "/api/v1/meta/schemas/apps/$app/default" | jq '.definitions.custom.properties | keys'
}

authz() {
  local as="${AS_ID:-}"
  say "authorization servers"
  okta GET /api/v1/authorizationServers | jq -r '.[] | "\(.id)\t\(.status)\t\(.name)\taud=\(.audiences|join(","))"'
  [ -z "$as" ] && { echo "set AS_ID=<your {px}-as id> to read scopes/claims/policies"; return; }
  say "scopes";   okta GET "/api/v1/authorizationServers/$as/scopes" | jq -r '.[] | "\(.name)\tdefault=\(.default)\tconsent=\(.consent)"'
  say "claims";   okta GET "/api/v1/authorizationServers/$as/claims" | jq -r '.[] | "\(.name)\t\(.claimType)\t\(.valueType)\t\(.value)"'
  say "policies + rules"
  for p in $(okta GET "/api/v1/authorizationServers/$as/policies" | jq -r '.[].id'); do
    okta GET "/api/v1/authorizationServers/$as/policies/$p/rules" | jq -r '.[] | "\(.name)\tgrants=\(.conditions.grantTypes.include|join(","))\tscopes=\(.conditions.scopes.include|join(","))"'
  done
  say "signing keys"; okta GET "/api/v1/authorizationServers/$as/credentials/keys" | jq -r '.[] | "\(.kid)\t\(.status)"'
  say "discovery";    curl -s "$OKTA_DOMAIN/oauth2/$as/.well-known/oauth-authorization-server" | jq '{issuer, jwks_uri}'
}

logs() {
  local since until; since=$(date -u -d '-1 hour' +%Y-%m-%dT%H:%M:%SZ 2>/dev/null || date -u -v-1H +%Y-%m-%dT%H:%M:%SZ); until=$(date -u +%Y-%m-%dT%H:%M:%SZ)
  say "bounded: last hour, newest first"
  oktaq /api/v1/logs since="$since" until="$until" sortOrder=DESCENDING limit=5 | jq -r '.[] | "\(.published)\t\(.eventType)\t\(.actor.alternateId)"'
  say "filter: user.lifecycle.create"
  oktaq /api/v1/logs since="$since" filter='eventType eq "user.lifecycle.create"' limit=5 | jq -r '.[] | "\(.published)\t\(.target[0].alternateId)"'
  say "q: keyword ($PX)"
  oktaq /api/v1/logs since="$since" q="$PX" limit=5 | jq -r '.[] | "\(.published)\t\(.eventType)"'
  say "polling: since only + ASCENDING; keep the rel=next URL and call it again later"
  local next
  next=$(HDR=1 oktaq /api/v1/logs since="$since" sortOrder=ASCENDING limit=5 2>&1 >/dev/null | grep -i 'rel="next"' | sed -E 's/.*<([^>]+)>.*/\1/')
  echo "next: $next"
  [ -n "$next" ] && okta GET "$next" | jq 'length'
}

paging() {
  say "page 1 with headers (Link + X-Rate-Limit-*)"
  HDR=1 okta GET "/api/v1/users?limit=2" | jq -r '.[].profile.login'
  say "follow rel=next up to 5 pages (groups, limit=2)"
  local url="$OKTA_DOMAIN/api/v1/groups?limit=2" n=0
  while [ -n "$url" ] && [ $n -lt 5 ]; do
    n=$((n+1))
    local hdrs; hdrs=$(mktemp)
    okta GET "$url" -D "$hdrs" | jq -r --arg n "$n" '"page \($n): " + ([.[].profile.name] | join(", "))'
    grep -i '^x-rate-limit-remaining' "$hdrs"
    url=$(grep -i '^link:.*rel="next"' "$hdrs" | sed -E 's/.*<([^>]+)>.*/\1/' | tr -d '\r')
    rm -f "$hdrs"
  done
  say "reset time"
  local reset; reset=$(okta GET "/api/v1/apps?limit=1" -D - -o /dev/null | grep -i '^x-rate-limit-reset' | awk '{print $2}' | tr -d '\r')
  echo "X-Rate-Limit-Reset=$reset -> $(date -u -d "@$reset" 2>/dev/null || date -u -r "$reset")"
}

errors() {
  say "404 E0000007";  okta GET /api/v1/users/00u000000000000000 | jq -c '{errorCode, errorSummary}'
  say "401 E0000011";  curl -s -H "Authorization: SSWS not-a-token" "$OKTA_DOMAIN/api/v1/users/me" | jq -c '{errorCode, errorSummary}'
  say "405 E0000022";  okta DELETE /api/v1/users | jq -c '{errorCode, errorSummary}'
  say "400 E0000001 validation (nothing is created)"
  okta POST "/api/v1/users?activate=false" -d "{\"profile\":{\"firstName\":\"B\",\"lastName\":\"E\",\"email\":\"not-an-email\",\"login\":\"$PX-bad\"}}" | jq -c '{errorCode, errorSummary, causes: [.errorCauses[].errorSummary]}'
  say "400 E0000031 invalid search/filter"; oktaq /api/v1/users filter='profile.department co "Sal"' | jq -c '{errorCode, errorSummary}'
  say "400 E0000037 type mismatch";         okta GET "/api/v1/users?limit=abc" | jq -c '{errorCode, errorSummary}'
  say "400 E0000003 malformed JSON";        okta POST /api/v1/groups -d '{"profile":' | jq -c '{errorCode, errorSummary}'
}

sections="whoami oauth_token users_read user_lifecycle groups apps authz logs paging errors"
if [[ "${BASH_SOURCE[0]}" == "$0" ]]; then
  s="${1:-}"; s="${s//-/_}"
  if [ -z "$s" ] || ! [[ " $sections " == *" $s "* ]]; then
    echo "usage: $0 <section>   sections: ${sections//_/-}"; exit 0
  fi
  "$s"
fi
