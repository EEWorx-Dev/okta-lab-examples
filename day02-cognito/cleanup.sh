#!/usr/bin/env bash
# Lab 2.4 clean-up (AWS side). Deletes the domain, then the user pool, which also deletes its app clients,
# identity providers, styles and users. Okta-side clean-up (IdP, routing rule, apps, JIT user) is in the lab guide.
set -euo pipefail
: "${AWS_REGION:?set AWS_REGION}"
export AWS_REGION AWS_DEFAULT_REGION="$AWS_REGION"
AWS="aws ${AWS_ENDPOINT_URL_COGNITO:+--endpoint-url $AWS_ENDPOINT_URL_COGNITO} cognito-idp"
set -a; source ./cognito-out.env; set +a
echo "Deleting domain ${COGNITO_DOMAIN_PREFIX:-(none)} and user pool $COGNITO_POOL_ID in $AWS_REGION"
read -r -p "Type the pool ID to confirm: " CONFIRM
[ "$CONFIRM" = "$COGNITO_POOL_ID" ] || { echo "Not confirmed; nothing deleted."; exit 1; }
if [ -n "${COGNITO_DOMAIN_PREFIX:-}" ]; then
  $AWS delete-user-pool-domain --user-pool-id "$COGNITO_POOL_ID" --domain "$COGNITO_DOMAIN_PREFIX"
fi
$AWS delete-user-pool --user-pool-id "$COGNITO_POOL_ID"
mv cognito-out.env "cognito-out.deleted-$(date +%Y%m%d%H%M%S).env"
echo "Deleted. Check: aws cognito-idp list-user-pools --max-results 20 --query \"UserPools[?starts_with(Name, '${PX:-}-')]\""
