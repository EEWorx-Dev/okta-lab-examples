#!/usr/bin/env bash
# Lab 2.4 Part B: add Okta as an OIDC identity provider to the Part A user pool, plus a second app client
# ($PX-lab-app) that signs in only through Okta. Needs cognito-out.env from Part A and, from your
# {px}-Lab Cognito Broker app in Okta: OKTA_BROKER_CLIENT_ID, OKTA_BROKER_CLIENT_SECRET, OKTA_IDP_ISSUER.
set -euo pipefail
: "${PX:?set PX}" "${AWS_REGION:?set AWS_REGION}" "${OKTA_BROKER_CLIENT_ID:?}" "${OKTA_BROKER_CLIENT_SECRET:?}" "${OKTA_IDP_ISSUER:?}"
export AWS_REGION AWS_DEFAULT_REGION="$AWS_REGION"
AWS="aws ${AWS_ENDPOINT_URL_COGNITO:+--endpoint-url $AWS_ENDPOINT_URL_COGNITO} cognito-idp"
set -a; source ./cognito-out.env; set +a
PROVIDER="$PX-okta"                       # Cognito provider names: 1-32 chars, no spaces or underscores
APP_CALLBACK="http://localhost:8090/callback"   # nothing listens here: copy the code from the address bar

echo "1/3 OIDC identity provider $PROVIDER (issuer ${OKTA_IDP_ISSUER%/})"
DETAILS=$(jq -n --arg id "$OKTA_BROKER_CLIENT_ID" --arg secret "$OKTA_BROKER_CLIENT_SECRET" --arg iss "${OKTA_IDP_ISSUER%/}" \
  '{client_id: $id, client_secret: $secret, attributes_request_method: "GET", oidc_issuer: $iss, authorize_scopes: "openid email profile"}')
$AWS create-identity-provider --user-pool-id "$COGNITO_POOL_ID" --provider-name "$PROVIDER" --provider-type OIDC \
  --provider-details "$DETAILS" \
  --attribute-mapping '{"email":"email","email_verified":"email_verified","given_name":"given_name","family_name":"family_name"}' >/dev/null

echo "2/3 app client $PX-lab-app (federated sign-in through $PROVIDER only)"
CLIENT_JSON=$($AWS create-user-pool-client --user-pool-id "$COGNITO_POOL_ID" --client-name "$PX-lab-app" \
  --generate-secret --allowed-o-auth-flows-user-pool-client --allowed-o-auth-flows code \
  --allowed-o-auth-scopes openid email profile --supported-identity-providers "$PROVIDER" \
  --callback-urls "[\"$APP_CALLBACK\"]" --logout-urls "[\"http://localhost:8090/\"]" \
  --query 'UserPoolClient.{id:ClientId,secret:ClientSecret}' --output json)
APP_ID=$(echo "$CLIENT_JSON" | jq -r .id); APP_SECRET=$(echo "$CLIENT_JSON" | jq -r .secret)
$AWS create-managed-login-branding --user-pool-id "$COGNITO_POOL_ID" --client-id "$APP_ID" --use-cognito-provided-values >/dev/null \
  || echo "  ! could not create the managed login style: create one in the console (Managed login > Styles)"

echo "3/3 appending to cognito-out.env"
umask 077
cat >> cognito-out.env <<OUT
COGNITO_OKTA_PROVIDER=$PROVIDER
COGNITO_APP_CLIENT_ID=$APP_ID
COGNITO_APP_CLIENT_SECRET=$APP_SECRET
COGNITO_APP_CALLBACK=$APP_CALLBACK
OUT
cat <<MSG

Done. In Okta, the {px}-Lab Cognito Broker app's sign-in redirect URI must be exactly:
  $COGNITO_DOMAIN/oauth2/idpresponse
Open this in a private window (goes straight to Okta because of identity_provider=):
  $COGNITO_DOMAIN/oauth2/authorize?identity_provider=$PROVIDER&response_type=code&client_id=$APP_ID&scope=openid+email+profile&redirect_uri=$APP_CALLBACK
Then exchange the code (Cognito accepts client_secret_basic or client_secret_post here; both verified Nov 23, 2026):
  curl -s -u "\$COGNITO_APP_CLIENT_ID:\$COGNITO_APP_CLIENT_SECRET" $COGNITO_DOMAIN/oauth2/token \\
    -d grant_type=authorization_code -d redirect_uri=$APP_CALLBACK -d code=PASTE_CODE | jq .
MSG
