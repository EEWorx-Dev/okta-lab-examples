# Okta lab pack v1.4 (Nov 23, 2026): live dry run of optional Lab 2.4 (Cognito federation)

Run: shared org trial-9871328.okta.com (Super Admin SSWS token, prefix dry-) and a new AWS account
(IAM user with Cognito permissions only, Cognito in ap-south-1, AWS CLI 2.42.1). Browser sign-ins were real,
scripted with headless Chromium (Playwright). All dry- objects were deleted afterwards.

## Results
| Step | Result | Notes |
|---|---|---|
| A1 part-a-cognito-idp.sh (pool ESSENTIALS, managed login v2 domain, CLI style, confidential client, test user) | PASS | Discovery doc issuer/endpoints match; token_endpoint_auth_methods_supported = basic, post |
| A2 okta-idp-trainer.sh (OIDC IdP, filter, auto-link, JIT + group, routing rule app AND login regex) | PASS | Rule at priority 1, Default Rule moved to 2 (back to 1 after clean-up). maxClockSkew 120000 stored as 0 |
| A3 Default IdP→Okta mapping | PASS | login/email ← email, firstName/lastName ← IdP firstName/lastName (from given_name/family_name); no edit needed |
| A4 Sign-in Okta → Cognito managed login → Okta → app | FAIL then PASS (fixed) | Cognito pre-fills Username with the email (login_hint) → "Incorrect username or password." Fixed with --alias-attributes email; retested on a new pool: PASS |
| A5 JIT | PASS | Org JIT setting on (not readable via public API; inferred from success). User Cora Cognito in dry-Cognito Users |
| A6 {px}-federated rule (Any 1 factor) for passwordless JIT user | PASS | policy.evaluate_sign_on matched dry-federated; global session policy didn't ask for a password |
| A7 idp claim / System Log | PASS | idp = IdP id (0oa…); Sam's = org id (00o…); amr ["pwd"]. Events: user.lifecycle.create, user.authentication.auth_via_social ("JIT provisioned new Okta User" / "Account linked to existing Okta User"), group.user_membership.add, policy.evaluate_sign_on, user.session.start, app.oauth2.authorize.code |
| A8 Sam (password) unaffected by routing rule | PASS | |
| A9 Stretch: Cognito user with Sam's email via IdP authorize URL | PASS | 400 "Transformed username 'dry-sam.sales@example.com' is invalid."; log user.authentication.auth_via_IDP FAILURE "Unable to match transformed username"; Sam not linked |
| A10 Okta sign-out → Cognito session survives | PASS | Second sign-in returned without Cognito password |
| B1 Okta broker app + part-b-okta-as-idp.sh | PASS | |
| B2 Sign-in via Cognito managed login (identity_provider=dry-okta) → Okta as Sam → code | PASS | |
| B3 Cognito token exchange client_secret_basic / client_secret_post | PASS / PASS | ID token iss = pool, cognito:username dry-okta_<Sam sub>, identities, email_verified true |
| B4 Okta broker app default client_secret_basic vs client_secret_post | PASS / PASS | Okta logged clientAuthType client_secret_post and accepted it even with the app on basic |
| B5 list-users EXTERNAL_PROVIDER | PASS | |
| B6 Cognito /logout → Okta session survives | PASS | Cognito cookies cleared; re-auth without Okta password |
| Clean-up tool list / --apply / re-run | PASS | Exactly 9 dry- objects (rule, IdP, 2 apps, policy, 2 groups, 2 users) → removed → 0 |
| AWS clean-up (delete domain, delete pool ×2) | PASS | list-user-pools [] ; describe-user-pool ResourceNotFound |

## Changes
- lab-code/day02-cognito/part-a-cognito-idp.sh: `--alias-attributes email` on the pool.
- Participant guide Lab 2.4: email pre-fill and alias; mapping step is check-only; real System Log event types;
  idp/amr claims; Part B keeps default client auth; new troubleshooting row; stretch shows exact error; JIT setting not API-readable.
- Trainer guide: version note, v1.4 change line, Known limits (c)(d)(e)(f) resolved, live results rows 2.4 A/B,
  clean-up tool IdP handling verified, privileged-steps row simplified, pitfalls updated.
- Comments/READMEs: okta-idp-trainer.sh, part-b script, cleanup-shared-org.mjs, day02-cognito/README.md, lab-code/README.md.

## Still unverified
- Whether a participant (non-Super-Admin) role can save the OIDC IdP, mapping and routing rule.
- Admin Console labels of the IdP and routing-rule forms (API only in the dry run).
- Which client auth method Okta uses at Cognito's token endpoint (not observable without CloudTrail; irrelevant, both accepted).
- cleanup.sh itself (interactive); its two delete commands were run and verified.
- Spring Boot app: the code exchange was done by script against the org authorization server, not via the app/{px}-as.
