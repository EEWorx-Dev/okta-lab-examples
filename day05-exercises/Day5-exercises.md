# Day 5 — Authentication & OIDC Endpoints

**Okta IAM Training · API & SDK Track · Participant exercises (Labs 5.1–5.4)**

Extracted from the Participant Lab Guide (Version 1.6 · November 2026), with two corrections applied for current lab-code (v1.7.3+):

1. Lab 5.4 authorizes `GET /api/orders` with `PERM_orders:read` from the `permissions` claim (the printed guide still says `SCOPE_orders:read`). Lab 5.3 now includes that claim.
2. Demo-user note: **Parth is Sales only**, not an FC Admin. Use Abhi or Shwetha to demo delete. (This does not change Labs 5.2–5.4, which use Sam on your `{px}-as`.)

Module 8B. Day 4 called Okta as an admin; today your apps ask Okta for tokens. You run Authorization Code + PKCE by hand, add a custom scope and claims on your own authorization server (`{px}-as`), and protect a Spring Boot API with the resulting access token. The Classic Authentication API lab (5.1) is Optional/Stretch.

Source code is not copied into this pack. Use [`../day05-resource-server`](../day05-resource-server) for Lab 5.4 and [`../tools`](../tools) for PKCE and JWT decoding. Setup, troubleshooting, and the live SPA / authorization showcase are in [Day5-setup.md](Day5-setup.md) and [Day5-authz-showcase.md](Day5-authz-showcase.md).

---

## Lab 5.1 Authentication API (Classic): primary auth and MFA verify

| Field | Detail |
|---|---|
| **Objective** | Walk the `/api/v1/authn` state machine from username and password to a one-time `sessionToken`, including an MFA verify step. |
| **Prerequisites** | Sam Sales enrolled in Okta Verify (Lab 3.2). |
| **Estimated time** | 30 min · Optional/Stretch |
| **Okta docs** | [Authentication API (Classic)](https://developer.okta.com/docs/reference/api/authn/); [API changes after the Identity Engine upgrade](https://developer.okta.com/docs/guides/oie-upgrade-api-changes/main/) |

**SHARED-ORG NOTE.** Only your own `{px}-Sales` session policy changes, so it's safe in the shared org. Restore the rule when you finish, because later labs expect the Lab 3.2 settings.

**TRIAL-ORG NOTE.** Integrator Free Plan orgs run Identity Engine. `/api/v1/authn` is a Classic Engine API that still works in many Identity Engine cases, but app sign-in policies, passwordless and the audience parameter aren't supported. If your org's response differs from the steps, record it: that's the upgrade lesson. The Identity Engine way to do native MFA is Direct Authentication (Lab 8.2, Optional/Stretch).

### Steps

1. To make the global session policy ask for MFA: edit the `{px}-Sales` session rule (Lab 3.2) and require multifactor authentication. Save.

2. Primary authentication as a public app (no `Authorization` header):

```bash
# Primary auth
curl -s -X POST "$OKTA_DOMAIN/api/v1/authn" \
  -H "Content-Type: application/json" -H "Accept: application/json" \
  -d '{"username":"{samLogin}","password":"{samPassword}"}' \
  | tee authn.json | jq '{status, stateToken, factors: [._embedded.factors[]? | {id, factorType, provider}]}'
```

3. Expect status `MFA_REQUIRED` and a list of factors. Pick the Okta Verify TOTP factor (`factorType` `token:software:totp`) and verify it with the 6-digit code from the app.

```bash
# Verify TOTP
curl -s -X POST "$OKTA_DOMAIN/api/v1/authn/factors/$FACTOR_ID/verify" \
  -H "Content-Type: application/json" \
  -d "{\"stateToken\":\"$STATE_TOKEN\",\"passCode\":\"123456\"}" \
  | jq '{status, sessionToken, expiresAt}'
```

Use the current 6-digit code from Okta Verify, not the placeholder `123456`.

4. Expect status `SUCCESS` and a `sessionToken`. It's one-time and short-lived.

5. Exchange it for a browser session: in a private window, open

```
https://{yourOktaDomain}/login/sessionCookieRedirect?token={sessionToken}&redirectUrl=https://{yourOktaDomain}/app/UserHome
```

Sam's dashboard opens without a sign-in prompt.

6. Put the `{px}-Sales` session rule back the way it was in Lab 3.2.

### Checkpoints — expected results

- You saw `MFA_REQUIRED` then `SUCCESS`, with a `stateToken` carried between calls.
- The `sessionToken` opened Sam's dashboard once; reusing it fails.
- The `{px}-Sales` session rule is restored.

### Stretch challenge

★ Verify with Okta Verify push instead: POST the verify call for the push factor without a `passCode`, then poll the `_links.next` href with the same `stateToken` until `factorResult` changes from `WAITING`. (Only if your trainer has enabled push for the class.)

---

## Lab 5.2 Authorization Code + PKCE by hand, then `/userinfo`, `/introspect`, `/revoke`

| Field | Detail |
|---|---|
| **Objective** | Run the Authorization Code flow with PKCE using only a browser and curl, and use every OIDC endpoint on the tokens. |
| **Prerequisites** | Lab 1.2 (`{px}-Lab Web App` and its secret). |
| **Estimated time** | 40 min · Core |
| **Okta docs** | [Authorization Code with PKCE](https://developer.okta.com/docs/guides/implement-grant-type/authcodepkce/main/); [OAuth 2.0 / OIDC API (custom authorization servers)](https://developer.okta.com/docs/api/openapi/okta-oauth/oauth/customas); [Refresh access tokens](https://developer.okta.com/docs/guides/refresh-tokens/) |

**SHARED-ORG NOTE.** Everything here runs against your own authorization server and your own app, so there's nothing to coordinate. Use Sam's prefixed username when you sign in.

### Steps

1. On `{px}-Lab Web App` → General → Edit: add the sign-in redirect URI `http://localhost:8765/callback` and tick the Refresh Token grant. Save. (Nothing listens on port 8765; you'll copy the code from the address bar.)

2. Generate PKCE values and the `/authorize` URL with the helper script, then open the URL in a private window and sign in as Sam.

```bash
# PKCE + authorize URL
source lab-code/tools/pkce.sh "$OKTA_DOMAIN/oauth2/$AS_ID" "$WEB_CLIENT_ID" \
  http://localhost:8765/callback "openid profile email offline_access"
```

(If your checkout is this repo, the script is `tools/pkce.sh`.)

3. The browser ends on `http://localhost:8765/callback?code=...&state=...`. Check that `state` matches `$STATE` and copy the code into `CODE`. Codes are short-lived and single-use, so exchange it at once.

```bash
# Exchange the code
curl -s -u "$WEB_CLIENT_ID:$WEB_CLIENT_SECRET" "$OKTA_DOMAIN/oauth2/$AS_ID/v1/token" \
  -d grant_type=authorization_code -d "code=$CODE" \
  -d redirect_uri=http://localhost:8765/callback \
  -d "code_verifier=$CODE_VERIFIER" \
  | tee tokens.json | jq '{token_type, expires_in, scope}'
export AT=$(jq -r .access_token tokens.json)
export IDT=$(jq -r .id_token tokens.json)
export RT=$(jq -r .refresh_token tokens.json)
lab-code/tools/jwt-decode.sh "$IDT"
lab-code/tools/jwt-decode.sh "$AT"
```

4. Compare the two tokens: the ID token's `aud` is your client ID and its `nonce` matches `$NONCE`; the access token's `aud` is `{audience}` and it carries `scp`.

```bash
# userinfo, introspect, keys
curl -s -H "Authorization: Bearer $AT" "$OKTA_DOMAIN/oauth2/$AS_ID/v1/userinfo" | jq .
curl -s -u "$WEB_CLIENT_ID:$WEB_CLIENT_SECRET" "$OKTA_DOMAIN/oauth2/$AS_ID/v1/introspect" \
  -d "token=$AT" -d token_type_hint=access_token | jq '{active, scope, exp}'
curl -s "$OKTA_DOMAIN/oauth2/$AS_ID/v1/keys" | jq '.keys[].kid'
```

5. Use the refresh token once, then revoke it and try again.

```bash
# Refresh and revoke
curl -s -u "$WEB_CLIENT_ID:$WEB_CLIENT_SECRET" "$OKTA_DOMAIN/oauth2/$AS_ID/v1/token" \
  -d grant_type=refresh_token -d "refresh_token=$RT" \
  -d "scope=openid offline_access" \
  | jq '{expires_in, refresh_token: (.refresh_token|.[0:12])}'
curl -s -o /dev/null -w "%{http_code}\n" \
  -u "$WEB_CLIENT_ID:$WEB_CLIENT_SECRET" \
  "$OKTA_DOMAIN/oauth2/$AS_ID/v1/revoke" \
  -d "token=$RT" -d token_type_hint=refresh_token
```

6. Revoke the access token, then introspect it again.

### Checkpoints — expected results

- `/token` returned an ID token, an access token and a refresh token.
- The access token's `kid` is in `/keys`.
- `/introspect` says `active: true` before revoke and `active: false` after.
- After revoking the refresh token, a refresh attempt fails with `invalid_grant`.

### Stretch challenge

★ Send the same code twice, and send a wrong `code_verifier`. Record both errors. Then explain why a revoked access token is still accepted by an API that validates JWTs locally, and what that means for access-token lifetime.

---

## Lab 5.3 Custom scope, custom claims, access policy and Token Preview

| Field | Detail |
|---|---|
| **Objective** | Build an access token that carries the `orders:read` scope, a `department` claim, and a `permissions` claim, tested in Token Preview and Postman. |
| **Prerequisites** | Lab 5.2. |
| **Estimated time** | 40 min · Core |
| **Okta docs** | [Create an authorization server](https://developer.okta.com/docs/guides/customize-authz-server/main/); [Customize tokens with custom claims](https://developer.okta.com/docs/guides/customize-tokens-returned-from-okta/main/); [Authorization servers](https://developer.okta.com/docs/concepts/auth-servers/); [Test the Okta REST APIs with Postman](https://developer.okta.com/docs/reference/rest/) |

**SHARED-ORG NOTE.** Scopes, claims and access policies live on your own server, so you don't need a prefix on `orders:read`, `department`, or `permissions`, and nobody else's tokens change. Managing scopes, claims and policies needs API Access Management Administrator (or Super Admin). Never add them to the shared `default` server.

### Steps

1. Security → API → Authorization Servers → `{px}-as` (in this shared org, not `default`). Note the Issuer URI and the Audience (`{audience}`).

2. Scopes tab → Add Scope. Name: `orders:read`, display phrase `Read your orders`, no consent. Create.

3. Directory → People → Sam → Profile → Edit: set Department to `Sales` (a base profile attribute).

4. Claims tab → Add Claim. Name: `department`; include in Access Token; Always; value type Expression; value `user.profile.department`; include in Any scope. Create.

5. **Add the `permissions` claim** (required for Lab 5.4). The current resource-server code authorizes `GET /api/orders` with `@PreAuthorize("hasAuthority('PERM_orders:read')")`. That authority comes from a custom access-token claim named exactly `permissions`, not from `scp` alone. A token with `orders:read` in `scp` but no `permissions` claim gets **403**.

   Claims tab → Add Claim. Name: `permissions`; include in Access Token; Always; value type Expression; include in Any scope. A simple version that makes GET work for Sam:

   ```
   user.profile.department == "Sales" ? Arrays.flatten("orders:read") : {}
   ```

   Or, if you already have a `{px}-Sales` group:

   ```
   user.isMemberOfGroupName("{px}-Sales") ? Arrays.flatten("orders:read", "orders:create") : Arrays.flatten("orders:read")
   ```

6. Access Policies tab → Add New Access Policy. Name: `{px}-Lab Web App policy`, assigned to the client `{px}-Lab Web App`. Add a rule: grant type Authorization Code (refresh tokens follow from the `offline_access` scope plus the app's Refresh Token grant), any user assigned the app, any scopes, access token lifetime 1 hour. Make sure this policy is above `{px}-Lab policy` from Lab 1.2 (and above any catch-all policy).

7. Token Preview tab: client `{px}-Lab Web App`, grant type Authorization Code, user Sam, scopes `openid orders:read`. Click Preview Token and read both tokens and the evaluation details. Confirm `scp` contains `orders:read`, `department` is `Sales`, and `permissions` is present. The ID token should **not** have `department` or `permissions`.

8. Postman: add `https://oauth.pstmn.io/v1/callback` as a sign-in redirect URI on `{px}-Lab Web App`.

9. In Postman create `GET {{url}}/oauth2/{authServerId}/v1/userinfo` (or the full URL). Authorization tab: OAuth 2.0, grant type Authorization Code (With PKCE), tick Authorize using browser, Auth URL `.../oauth2/{authServerId}/v1/authorize`, Access Token URL `.../oauth2/{authServerId}/v1/token`, your client ID and secret, code challenge method SHA-256, scope `openid profile orders:read`, client authentication as Basic Auth header. Get New Access Token, sign in as Sam, Use Token, Send.

10. Create `POST .../oauth2/{authServerId}/v1/introspect` with Basic Auth (client ID / secret) and an `x-www-form-urlencoded` body `token={{access token}}`, `token_type_hint=access_token`. Send.

### Checkpoints — expected results

- Token Preview shows `scp` containing `orders:read`, `department: Sales`, and a `permissions` array that includes `orders:read` in the access token. The ID token has neither `department` nor `permissions`.
- The Postman token decodes to the same claims; `/userinfo` returns Sam's profile claims.
- `/introspect` returns `active: true` with your scopes.
- Debrief answer: those custom claims are in the access token only because you chose Access Token as the token type.

### Stretch challenge

★ Add a `groups` claim to the ID token (value type Groups, filter Starts with `{px}-Sales`), or a claim from the Day 2 app profile with the expression `appuser.costCenter`. Verify with Token Preview.

---

## Lab 5.4 Protect a Spring Boot API with the access token (resource server)

| Field | Detail |
|---|---|
| **Objective** | Run a resource server that accepts only access tokens from your authorization server. The method rule is `PERM_orders:read` (from the `permissions` claim). The filter chain also requires `SCOPE_orders:read`. |
| **Prerequisites** | Lab 5.3 (a **new** token with `orders:read` in `scp` and in `permissions`). Java track. Node track: see the stretch. |
| **Estimated time** | 30 min · Core |
| **Okta docs** | [Protect your API endpoints (Spring Boot)](https://developer.okta.com/docs/guides/protect-your-api/springboot/main/); [Validate access tokens](https://developer.okta.com/docs/guides/validate-access-tokens/java/main/); [Okta Spring Boot starter](https://github.com/okta/okta-spring-boot) |

**Correction vs printed Guide v1.6.** The printed guide says `/api/orders` requires the `SCOPE_orders:read` authority. That was true in earlier code. Current lab-code (v1.7.3+) maps `scp` → `SCOPE_<name>` and the custom claim `permissions` → `PERM_<name>`, and `GET` / `POST` / `DELETE /api/orders` are authorized with `@PreAuthorize("hasAuthority('PERM_orders:read')")` (or `create` / `delete`). A token that has `orders:read` in `scp` but no `permissions` claim gets **403** (`insufficient_scope`, missing `PERM_orders:read`).

### Steps

1. Open `lab-code/day05-resource-server` (in this repo: [`../day05-resource-server`](../day05-resource-server)). The issuer and audience come from `OKTA_ISSUER` (`https://{yourOktaDomain}/oauth2/{authServerId}`) and `OKTA_AUDIENCE` (`{audience}`); without them it falls back to the trial-org default server — which is the wrong server in this shared org. Read `OrdersApiApplication.java`: `GET /api/orders` requires the `PERM_orders:read` authority.

```bash
# Run
cd lab-code/day05-resource-server
export OKTA_ISSUER=$OKTA_DOMAIN/oauth2/$AS_ID
export OKTA_AUDIENCE=$AUDIENCE
mvn spring-boot:run     # listens on http://localhost:8081
```

2. Call it with the Postman access token from Lab 5.3, with a token without `orders:read` / `permissions` (from Lab 5.2), with the ID token, and with no token.

```bash
# Calls
curl -s -w " [%{http_code}]\n" -H "Authorization: Bearer $AT_ORDERS" \
  http://localhost:8081/api/orders
curl -s -o /dev/null -w "no scope [%{http_code}]\n" -H "Authorization: Bearer $AT" \
  http://localhost:8081/api/orders
curl -s -o /dev/null -w "id token [%{http_code}]\n" -H "Authorization: Bearer $IDT" \
  http://localhost:8081/api/orders
curl -s -o /dev/null -w "none [%{http_code}]\n" http://localhost:8081/api/orders
```

3. Optional, over HTTPS: run `lab-code/https-lab/participant/lab-tunnel.sh api` and repeat the first call against `https://{px}-api.okta-lab.eeworx.dev/api/orders`. Same answers; the 401 response's `WWW-Authenticate` header now names `https://{px}-api.okta-lab.eeworx.dev`. You need the class `FRP_TOKEN` from the trainer; do not commit it. See [Day5-setup.md](Day5-setup.md) section 7.

### Checkpoints — expected results

| Call | HTTP | Why |
|---|---|---|
| Bearer token with `orders:read` in `scp` **and** `permissions` | **200** | Body has `caller`, `department` Sales, `scopes`, `permissions` |
| Token without `permissions` / `orders:read` | **403** | `insufficient_scope`, missing `PERM_orders:read` |
| ID token as Bearer | **401** | Wrong `aud` / not an access token |
| No token | **401** | `invalid_token` / full authentication required |
| A token from another participant's server (ask your neighbour) | **401** | Wrong `iss` |

If GET returns 403 with `missing PERM_orders:read`, add the `permissions` claim on **your** `{px}-as` (Lab 5.3 step 5), Token Preview, and get a **new** token. Do not point the API at the shared Orders server to fix this.

### Stretch challenge

★ Node track: protect an Express route with `@okta/jwt-verifier` (`verifyAccessToken(token, '{audience}')`) and check the `permissions` claim (and `claims.scp`). Java track: switch the resource server to opaque-token introspection and compare latency and revocation behaviour.

---

## Demo users (live trainer SPA, not required for Labs 5.2–5.4)

| Person | Group | `permissions` | Web channel |
|---|---|---|---|
| Elisha | Customers | `orders:read` | GET only |
| Parth | Sales only | `orders:read`, `orders:create` | GET and POST; DELETE 403 |
| Abhi, Shwetha | FC Admins | `orders:read`, `orders:create`, `orders:delete`, `admin` | GET, POST, and DELETE |
| Vishal | *(none)* | no `permissions` claim | `GET /api/orders` is 403 |

The authorization showcase walkthrough is in [Day5-authz-showcase.md](Day5-authz-showcase.md).
