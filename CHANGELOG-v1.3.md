# Okta lab pack v1.3 (23 Nov 2026): optional Amazon Cognito federation lab

v1.2 sources backed up in _work/src_backup_v1.2, the v1.2 guides in _work/v1.2-docs, the old zip in _work/lab-code-v1.2.zip.
Participant guide 51 pages (was 44), trainer guide 32 pages (was 26). Lab count 35, 5 of them Optional/Stretch.

## New: Lab 2.4 (Optional/Stretch, Day 2, outside the 4 hours): about 60 min (Part A 40, Part B 20) + 10 min clean-up
- Part A, Cognito as an OpenID Connect IdP for Okta: Cognito user pool (Essentials, admin-created users only), prefix
  domain with managed login, confidential app client with callback https://{yourOktaDomain}/oauth2/v1/authorize/callback,
  scopes openid email profile, a verified test user {px}-cog.user. In Okta: generic OIDC IdP {px}-Cognito (issuer
  https://cognito-idp.<region>.amazonaws.com/<poolId>, authorize/token/userInfo on the pool domain, JWKS from the issuer),
  username filter ^{px}-cog\..*@example\.com$, automatic linking, JIT into {px}-Cognito Users, attribute mapping, routing
  rule {px}-Cognito route (app = {px}-Lab Web App AND regex on login), app sign-in rule {px}-federated. Verified through
  the Spring Boot lab app and the System Log; shows that Okta's sign-out doesn't end the Cognito session.
- Part B, Okta as an OIDC IdP for Cognito: Okta web app {px}-Lab Cognito Broker (redirect .../oauth2/idpresponse),
  Cognito OIDC provider {px}-okta, second app client, code exchange and ID token review (identities claim,
  {px}-okta_<sub>, EXTERNAL_PROVIDER), Cognito /logout doesn't sign out of Okta, SAML read-through.
- Troubleshooting table, clean-up steps, stretch on the account-linking risk. SHARED-ORG NOTE with three options
  (trainer creates IdP + rule with a script, temporary role, or personal trial org).
- Client authentication: Cognito's token endpoint accepts client_secret_basic and client_secret_post (Part A is safe
  either way; Okta's IdP API doesn't document which one Okta sends). As a relying party Cognito sends only
  client_secret_post (Part B), while Okta web apps default to client_secret_basic: the guide says to try the default
  first and switch the app to client_secret_post by API if the System Log shows a client authentication failure.

## Other participant guide changes
- Day 2 intro, Lab 0.3 naming table (2.4 objects), Appendix A code pack (day02-cognito), Appendix B clean-up (2.4 items).
- Build: step sub-headings, a per-lab docs label ("Docs"), page break before 2.4; URLs with <placeholders> are not links.

## Trainer guide
- Front matter honesty note (2.4 not tested against AWS or the live org), v1.3 change entry, timing row for Day 2,
  decision item, Known limitations (six points to confirm, plus the Okta client-auth gap), privileged-steps rows for 2.4,
  new shared-org prep section 7 (Cognito federation; clean-up is now section 8), clean-up notes, dry-run checklist item,
  and the Lab 2.4 solution (expected outcomes, values, API body, pitfalls, timing).

## Code (lab-code.zip, 41 files, was 35)
- New day02-cognito/: part-a-cognito-idp.sh, part-b-okta-as-idp.sh, cleanup.sh, okta-idp-trainer.sh,
  cognito-lab.env.example, README.md. Prefix variables throughout; cognito-out.env is written step by step (mode 600)
  so cleanup.sh also works after a failed run; URLs passed as JSON lists so AWS CLI v1 doesn't try to fetch them.
- tools/cleanup-shared-org.mjs: also lists/removes {px}- IdP routing rules (IDP_DISCOVERY policy rules, never the
  Default Rule) and {px}- identity providers, before apps; needs okta.idps.manage with a Bearer token.
- README: day02-cognito row, version and test status.

## Verification
- Sources: AWS Cognito developer guide (federation endpoints, OIDC IdPs, token, userInfo, logout, attribute mapping,
  prefix domain, managed login branding), AWS Cognito pricing, AWS re:Post Okta walkthrough; Okta OIDC IdP guide,
  routing rules, global session/app sign-in policy rules, standard roles table, custom role permissions, Customizations >
  Other (JIT), the Okta management OpenAPI spec (IdP, IDP_DISCOVERY rules) and OAuth client-auth docs. All checked Nov 23, 2026.
- Scripts: run end to end with AWS CLI 1.46 against moto 5.2.5 (local Cognito mock; create-managed-login-branding isn't
  implemented there, so only its fallback ran); okta-idp-trainer.sh against a local request recorder; the clean-up tool
  against an extended local mock (IdP blocked while its rule exists; Default Rule and unprefixed objects untouched).
- Not tested: anything against a real AWS account or the live Okta org; Admin Console labels in the IdP form.
- Link check: all 92 hyperlinks in the two .docx files returned HTTP 200 (_work/urlcheck_v13.txt).
