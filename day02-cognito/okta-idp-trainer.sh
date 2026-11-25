#!/usr/bin/env bash
# Lab 2.4 Part A, trainer option for the SHARED org: create a participant's Okta OIDC IdP for their Cognito
# pool and a routing rule that applies only to that participant's app and Cognito test login.
# Run as a super admin (SSWS API token, or Bearer with okta.idps.manage + okta.policies.manage).
# Inputs: PX, OKTA_DOMAIN, OKTA_TOKEN, APP_ID (the participant's {px}-Lab Web App id, 0oa...),
#         the participant's cognito-out.env values (COGNITO_ISSUER, COGNITO_DOMAIN, COGNITO_BROKER_CLIENT_ID,
#         COGNITO_BROKER_CLIENT_SECRET), optional GROUP_ID (JIT users are added to it, e.g. {px}-Cognito Users).
# Verified live on Nov 23, 2026 (shared org, Super Admin SSWS token): IdP, username filter, auto-link, JIT group
# and routing rule created as intended; a real Okta -> Cognito -> Okta sign-in and JIT worked. Okta stored
# maxClockSkew as 0 (harmless). Compare the first result with the participant guide in the Admin Console.
set -euo pipefail
: "${PX:?}" "${OKTA_DOMAIN:?}" "${OKTA_TOKEN:?}" "${APP_ID:?}" "${COGNITO_ISSUER:?}" "${COGNITO_DOMAIN:?}" \
  "${COGNITO_BROKER_CLIENT_ID:?}" "${COGNITO_BROKER_CLIENT_SECRET:?}"
OKTA_DOMAIN="${OKTA_DOMAIN%/}"
H=(-H "Authorization: ${OKTA_AUTH_SCHEME:-SSWS} $OKTA_TOKEN" -H "Accept: application/json" -H "Content-Type: application/json")
okta() { curl -sS --fail-with-body "${H[@]}" "$@"; }
PXRE=$(printf '%s' "$PX" | sed 's/[.[\*^$()+?{|]/\\&/g')
FILTER="^${PXRE}-cog\\..*@example\\.com\$"           # only this participant's Cognito test logins

GROUPS_JSON='{"action":"NONE"}'
[ -n "${GROUP_ID:-}" ] && GROUPS_JSON=$(jq -n --arg g "$GROUP_ID" '{action:"ASSIGN", assignments:[$g]}')

IDP=$(jq -n --arg name "$PX-Cognito" --arg iss "$COGNITO_ISSUER" --arg dom "$COGNITO_DOMAIN" \
  --arg cid "$COGNITO_BROKER_CLIENT_ID" --arg sec "$COGNITO_BROKER_CLIENT_SECRET" --arg filter "$FILTER" --argjson groups "$GROUPS_JSON" '{
  type: "OIDC", name: $name,
  protocol: { type: "OIDC", scopes: ["openid","email","profile"],
    endpoints: {
      authorization: { binding: "HTTP-REDIRECT", url: ($dom + "/oauth2/authorize") },
      token:         { binding: "HTTP-POST",     url: ($dom + "/oauth2/token") },
      userInfo:      { binding: "HTTP-REDIRECT", url: ($dom + "/oauth2/userInfo") },
      jwks:          { binding: "HTTP-REDIRECT", url: ($iss + "/.well-known/jwks.json") } },
    issuer: { url: $iss },
    credentials: { client: { client_id: $cid, client_secret: $sec } } },
  policy: {
    accountLink: { action: "AUTO", filter: null },
    provisioning: { action: "AUTO", profileMaster: false, groups: $groups,
      conditions: { deprovisioned: { action: "NONE" }, suspended: { action: "NONE" } } },
    subject: { userNameTemplate: { template: "idpuser.email" }, matchType: "USERNAME", filter: $filter },
    maxClockSkew: 120000 } }')
echo "Creating IdP $PX-Cognito"
IDP_ID=$(okta -X POST "$OKTA_DOMAIN/api/v1/idps" -d "$IDP" | jq -r .id)

POLICY_ID=$(okta "$OKTA_DOMAIN/api/v1/policies?type=IDP_DISCOVERY" | jq -r '.[0].id')
RULE=$(jq -n --arg name "$PX-Cognito route" --arg app "$APP_ID" --arg idp "$IDP_ID" --arg re "$FILTER" '{
  type: "IDP_DISCOVERY", name: $name, priority: 1,
  conditions: {
    app: { include: [ { type: "APP", id: $app } ], exclude: [] },
    userIdentifier: { type: "IDENTIFIER", patterns: [ { matchType: "EXPRESSION", value: $re } ] } },
  actions: { idp: { providers: [ { type: "OIDC", id: $idp } ] } } }')
echo "Adding routing rule $PX-Cognito route to IdP discovery policy $POLICY_ID"
RULE_ID=$(okta -X POST "$OKTA_DOMAIN/api/v1/policies/$POLICY_ID/rules" -d "$RULE" | jq -r .id)
cat <<MSG
IdP id: $IDP_ID   routing rule id: $RULE_ID
Give the participant the IdP id. Their Cognito app client's callback must be $OKTA_DOMAIN/oauth2/v1/authorize/callback
(the IdP page in the Admin Console shows the exact Redirect URI). Remove later with tools/cleanup-shared-org.mjs.
MSG
