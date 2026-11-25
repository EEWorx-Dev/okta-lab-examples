# Lab 2.4 (Optional/Stretch): Amazon Cognito and Okta federation

Scripts for the AWS side of Lab 2.4. They use the AWS CLI against **your own AWS account** (never a
shared or production account) and name everything with your prefix. Needs AWS CLI v2 (`aws configure
--profile okta-lab`) and `jq`.

| Script | Part | What it does |
|---|---|---|
| `part-a-cognito-idp.sh` | A | User pool `$PX-okta-lab-pool` (Essentials tier, admin-created users only), prefix domain with managed login v2 and Cognito's default style, confidential app client `$PX-okta-broker` whose callback is `$OKTA_DOMAIN/oauth2/v1/authorize/callback`, test user `$PX-cog.user` (`$PX-cog.user@example.com`, email verified). Prints the values for Okta's OpenID Connect IdP form and writes them to `cognito-out.env`. |
| `part-b-okta-as-idp.sh` | B | Adds Okta as OIDC IdP `$PX-okta` to the same pool (issuer `OKTA_IDP_ISSUER`, attribute mapping email, email_verified, given_name, family_name) and app client `$PX-lab-app` that signs in only through Okta. Prints the test URL. |
| `cleanup.sh` | both | Deletes the domain and the user pool (which removes its clients, IdPs, styles and users) after you type the pool ID. |
| `okta-idp-trainer.sh` | A, trainer | Shared org only, Super Admin token: creates `{px}-Cognito` (OIDC IdP with a username filter, auto-link, JIT, optional group) and the routing rule `{px}-Cognito route` scoped to the participant's app and Cognito test login. |

```bash
cp cognito-lab.env.example cognito-lab.env      # fill in PX, OKTA_DOMAIN, AWS_REGION, AWS_PROFILE
set -a; source cognito-lab.env; set +a
./part-a-cognito-idp.sh                         # asks for the test user's password
# ... Okta steps from the lab guide ...
./part-b-okta-as-idp.sh                         # after you set OKTA_BROKER_CLIENT_ID/SECRET and OKTA_IDP_ISSUER
./cleanup.sh
```

`cognito-out.env` holds client secrets: keep it out of Git and chat, and delete it after the lab.

Cost: Cognito user pools on the Lite or Essentials tier have a free tier of 10,000 MAU for direct sign-in and
50 MAU for SAML/OIDC-federated users, per account; the Plus tier has no free tier
(https://aws.amazon.com/cognito/pricing/). These scripts set Essentials. Delete the pool when you're done.

Test status (v1.4, Nov 23, 2026): run end to end against a real AWS account (Cognito, ap-south-1, AWS CLI 2.42)
and the live shared Okta org. Part A (pool, managed login v2 domain and style, client, user, `okta-idp-trainer.sh`,
browser sign-in through Okta and Cognito, JIT, routing rule) and Part B (Okta provider, `$PX-lab-app`, sign-in,
code exchange with client_secret_basic and client_secret_post, EXTERNAL_PROVIDER user) passed. v1.4 adds
`--alias-attributes email` to the pool, because Okta pre-fills Cognito's Username field with the email.
`cleanup.sh` itself wasn't run (it asks for confirmation); its two delete commands were run and verified.
