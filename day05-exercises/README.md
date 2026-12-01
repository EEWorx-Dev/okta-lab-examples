# Day 5 exercises — resource server + SPA

Standalone, redistributable student pack for **Day 5** of the Okta IAM training (Authentication & OIDC Endpoints). You run Authorization Code + PKCE by hand, add a custom scope and claims on **your** authorization server (`{px}-as`), protect a Spring Boot API with the resulting access token, and (optionally) walk the live SPA and authorization showcase.

This folder holds the exercises and walkthroughs only. The lab source stays in the sibling folders, so this pack does not duplicate the code trees.

| File | What it is |
|---|---|
| [README.md](README.md) | This overview, prerequisites, demo users, and the Day 5 labs (steps, expected results, stretch challenges). |
| [Day5-setup.md](Day5-setup.md) / [Day5-setup.pdf](Day5-setup.pdf) | Participant setup walkthrough: tools, shared-org rules, live demo hosts, the `permissions` claim, optional HTTPS tunnel, troubleshooting. |
| [Day5-authz-showcase.md](Day5-authz-showcase.md) / [Day5-authz-showcase.pdf](Day5-authz-showcase.pdf) | Authorization showcase walkthrough: every `/api/authz/**` rule, expected results by demo user, key concepts, curl. |
| [Day5-exercises.md](Day5-exercises.md) / [Day5-exercises.pdf](Day5-exercises.pdf) | Participant-facing extract of Labs 5.1–5.4 from the Participant Lab Guide, with the corrections below applied. |

## Source code (not copied here)

| Path | Lab | How you use it |
|---|---|---|
| [`../day05-resource-server`](../day05-resource-server) | 5.4 + showcase | `OKTA_ISSUER` / `OKTA_AUDIENCE` then `mvn spring-boot:run` → `http://localhost:8081` |
| [`../day05-spa-client`](../day05-spa-client) | Trainer / optional demo | Live at `https://spa.okta-lab.eeworx.dev/`. You do not need to run this for the core labs. |
| [`../tools/pkce.sh`](../tools/pkce.sh), [`../tools/jwt-decode.sh`](../tools/jwt-decode.sh) | 5.2 | PKCE helper and local JWT decoder (do not paste tokens into an online decoder). |
| [`../https-lab/participant/lab-tunnel.sh`](../https-lab/participant/lab-tunnel.sh) | 5.4 optional | Public HTTPS name for your local API. |

The Orders API code is Spring Boot 4.1.3 / Spring Security 7.1.3. `GET` / `POST` / `DELETE /api/orders` are authorized with `@PreAuthorize("hasAuthority('PERM_orders:read')")` (or `create` / `delete`). The filter chain also requires `SCOPE_orders:read`. Both have to be present.

## Corrections applied in this pack

The printed Participant Lab Guide is still labelled **Version 1.6 · November 2026**. Two mistakes in that guide / the examples notes are fixed here:

1. **Lab 5.4 authority.** The guide says `/api/orders` requires `SCOPE_orders:read`. That was true in earlier code. Current lab-code (**v1.7.3+**) maps `scp` → `SCOPE_<name>` and the custom claim `permissions` → `PERM_<name>`, and the **method** rule is `hasAuthority('PERM_orders:read')`. A token that has `orders:read` in `scp` but no `permissions` claim gets **403** (`insufficient_scope`, missing `PERM_orders:read`). Lab 5.3 in this pack adds the `permissions` claim before you start 5.4.
2. **Parth's group.** Some earlier examples listed Parth as an FC Admin. **Parth is Sales only** (`orders:read`, `orders:create`). Use **Abhi** or **Shwetha** to demo delete / admin.

## Prerequisites

- Labs through Day 4 completed, and `okta-lab.env` from Lab 0.3 (`PX`, `OKTA_DOMAIN`, `AS_ID`, `AUDIENCE`, `WEB_CLIENT_ID`, `WEB_CLIENT_SECRET`). Typical audience is `api://{px}-labs`.
- Java 17+, Maven 3.9+, Node 18+, `git`, `jq`, `curl`.
- In the **shared training org**, do all scope / claim / policy work on **your** `{px}-as`. Never add them to the shared `default` server, and do not edit the trainer apps or the "Test Auth" server.
- Do not paste access tokens, refresh tokens, client secrets, or the class tunnel token into git, chat, or public sites.

## Demo users and groups

Used on the live trainer SPA (`https://spa.okta-lab.eeworx.dev/`) and Orders API (`https://api.okta-lab.eeworx.dev`). Group `permissions` come from **Directory → Groups → Profile**.

| Person | Group | `permissions` | What they can do on the web channel |
|---|---|---|---|
| **Elisha** | Customers | `orders:read` | GET only |
| **Parth** | Sales only | `orders:read`, `orders:create` | GET and POST; DELETE is 403 |
| **Abhi**, **Shwetha** | FC Admins | `orders:read`, `orders:create`, `orders:delete`, `admin` | GET, POST, and DELETE |
| **Vishal** | *(none of these groups)* | no `permissions` claim | `GET /api/orders` is **403** |

Other live memberships, for reference: Pooja is also in Customers; Govind is in Contractors (`orders:read`).

On the **mobile** channel (`?client=mobile`), `scp` and `permissions` are capped to `orders:read` even for an FC Admin. The `groups` claim is not capped, which is a teaching point in the [authorization showcase](Day5-authz-showcase.md).

Your core labs (5.2–5.4) use **your** app, **your** `{px}-as`, and **Sam** (prefixed username), not these trainer demo users.

---

## Labs

Times and levels match the Participant Lab Guide. Full wording, Okta doc links, and shared-org notes are in [Day5-exercises.md](Day5-exercises.md) and the [PDF](Day5-exercises.pdf).

### Lab 5.1 — Authentication API (Classic): primary auth and MFA verify

**30 min · Optional / Stretch.** Walk `/api/v1/authn` from username and password to a one-time `sessionToken`, including an MFA verify step.

**Prerequisites:** Sam enrolled in Okta Verify (Lab 3.2).

**Steps (summary):**

1. Edit the `{px}-Sales` session rule (Lab 3.2) and require multifactor authentication. Save.
2. Primary authentication as a public app (no `Authorization` header) against `$OKTA_DOMAIN/api/v1/authn` with Sam's username and password.
3. Expect `MFA_REQUIRED` and a factor list. Verify the Okta Verify TOTP factor (`token:software:totp`) with the 6-digit code.
4. Expect `SUCCESS` and a one-time, short-lived `sessionToken`.
5. Exchange it in a private window: `/login/sessionCookieRedirect?token={sessionToken}&redirectUrl=…/app/UserHome`. Sam's dashboard opens without a prompt.
6. Put the `{px}-Sales` session rule back the way it was in Lab 3.2.

**Expected results:**

- You saw `MFA_REQUIRED` then `SUCCESS`, with a `stateToken` carried between calls.
- The `sessionToken` opened Sam's dashboard once; reusing it fails.
- The `{px}-Sales` session rule is restored.

**Stretch:** Verify with Okta Verify push instead: POST the verify call for the push factor without a `passCode`, then poll `_links.next` with the same `stateToken` until `factorResult` changes from `WAITING`. (Only if your trainer has enabled push for the class.)

Integrator Free Plan orgs run Identity Engine. `/api/v1/authn` is a Classic Engine API that still works in many Identity Engine cases, but app sign-in policies, passwordless, and the audience parameter are not supported. If your org's response differs, record it. The Identity Engine way to do native MFA is Direct Authentication (Lab 8.2).

### Lab 5.2 — Authorization Code + PKCE by hand, then `/userinfo`, `/introspect`, `/revoke`

**40 min · Core.** Run the Authorization Code flow with PKCE using only a browser and curl, then use every OIDC endpoint on the tokens.

**Prerequisites:** Lab 1.2 (`{px}-Lab Web App` and its secret). Everything runs against **your** authorization server and **your** app.

**Steps (summary):**

1. On `{px}-Lab Web App` → General → Edit: add sign-in redirect `http://localhost:8765/callback` and tick the Refresh Token grant. Save. Nothing listens on 8765; you copy the code from the address bar.
2. Generate PKCE values and the `/authorize` URL with `lab-code/tools/pkce.sh`, open the URL in a private window, and sign in as Sam.
3. Confirm `state` matches `$STATE`, copy the code, and exchange it at once (`grant_type=authorization_code` plus `code_verifier`). Decode the ID token and access token with `tools/jwt-decode.sh`.
4. Compare the tokens: the ID token's `aud` is your client ID and its `nonce` matches `$NONCE`; the access token's `aud` is `{audience}` and it carries `scp`. Then call `/userinfo`, `/introspect`, and `/keys`.
5. Use the refresh token once, revoke it, and try again. Then revoke the access token and introspect it again.

**Expected results:**

- `/token` returned an ID token, an access token, and a refresh token.
- The access token's `kid` is in `/keys`.
- `/introspect` says `active: true` before revoke and `active: false` after.
- After revoking the refresh token, a refresh attempt fails with `invalid_grant`.

**Stretch:** Send the same code twice, and send a wrong `code_verifier`. Record both errors. Then explain why a revoked access token is still accepted by an API that validates JWTs locally, and what that means for access-token lifetime.

### Lab 5.3 — Custom scope, custom claims, access policy, and Token Preview

**40 min · Core.** Build an access token that carries the `orders:read` scope, a `department` claim, and a `permissions` claim, tested in Token Preview and Postman.

**Prerequisites:** Lab 5.2. Managing scopes, claims, and policies needs API Access Management Administrator (or Super Admin). **Never add them to the shared `default` server.**

**Steps:**

1. Security → API → Authorization Servers → `{px}-as` (in this shared org, not `default`). Note the Issuer URI and the Audience (`{audience}`).
2. Scopes tab → Add Scope. Name: `orders:read`, display phrase `Read your orders`, no consent. Create.
3. Directory → People → Sam → Profile → Edit: set Department to `Sales`.
4. Claims tab → Add Claim. Name: `department`; include in **Access Token**; Always; value type Expression; value `user.profile.department`; include in Any scope. Create.
5. **Also add the `permissions` claim** (required for Lab 5.4). Claims tab → Add Claim. Name: exactly `permissions`; include in **Access Token**; Always; value type Expression; include in Any scope. A simple version that makes GET work for Sam:

   ```
   user.profile.department == "Sales" ? Arrays.flatten("orders:read") : {}
   ```

   Or, if you already have a `{px}-Sales` group:

   ```
   user.isMemberOfGroupName("{px}-Sales") ? Arrays.flatten("orders:read", "orders:create") : Arrays.flatten("orders:read")
   ```

6. Access Policies tab → Add New Access Policy. Name: `{px}-Lab Web App policy`, assigned to `{px}-Lab Web App`. Add a rule: grant type Authorization Code (refresh tokens follow from `offline_access` plus the app's Refresh Token grant), any user assigned the app, any scopes, access token lifetime 1 hour. Place this policy **above** `{px}-Lab policy` from Lab 1.2 (and above any catch-all).
7. Token Preview: client `{px}-Lab Web App`, grant type Authorization Code, user Sam, scopes `openid orders:read`. Click Preview Token. Confirm `scp` contains `orders:read`, `department` is `Sales`, and `permissions` is present. The ID token should **not** have `department` or `permissions`.
8. Postman: add `https://oauth.pstmn.io/v1/callback` as a sign-in redirect URI on `{px}-Lab Web App`. Create `GET {{url}}/oauth2/{authServerId}/v1/userinfo` with OAuth 2.0, Authorization Code (With PKCE), SHA-256, scope `openid profile orders:read`. Get a new access token as Sam, Use Token, Send.
9. Create `POST .../v1/introspect` with Basic Auth (client ID / secret) and an `x-www-form-urlencoded` body `token={{access token}}`, `token_type_hint=access_token`. Send.

**Expected results:**

- Token Preview shows `scp` containing `orders:read`, `department: Sales`, and a `permissions` array that includes `orders:read`. The ID token does not have `department` or `permissions`.
- The Postman token decodes to the same claims; `/userinfo` returns Sam's profile claims.
- `/introspect` returns `active: true` with your scopes.
- Debrief: those custom claims are in the access token only because you chose Access Token as the token type.

**Stretch:** Add a `groups` claim to the ID token (value type Groups, filter Starts with `{px}-Sales`), or a claim from the Day 2 app profile with the expression `appuser.costCenter`. Verify with Token Preview.

### Lab 5.4 — Protect a Spring Boot API with the access token (resource server)

**30 min · Core.** Run a resource server that accepts only access tokens from **your** authorization server. The method rule is `PERM_orders:read` (from the `permissions` claim). The filter chain also requires `SCOPE_orders:read`.

**Prerequisites:** Lab 5.3 (a **new** token with both `orders:read` in `scp` and `orders:read` in `permissions`). Java track. Node track: see the stretch.

**Steps:**

1. Open [`../day05-resource-server`](../day05-resource-server). Issuer and audience come from `OKTA_ISSUER` (`https://{yourOktaDomain}/oauth2/{authServerId}`) and `OKTA_AUDIENCE` (`{audience}`). Read `OrdersApiApplication.java`: `GET /api/orders` is `@PreAuthorize("hasAuthority('PERM_orders:read')")`.

   ```bash
   cd day05-resource-server
   export OKTA_ISSUER=$OKTA_DOMAIN/oauth2/$AS_ID
   export OKTA_AUDIENCE=$AUDIENCE
   mvn spring-boot:run     # listens on http://localhost:8081
   ```

2. Call it with the Postman access token from Lab 5.3 (`AT_ORDERS`), with a token without `orders:read` / `permissions` (from Lab 5.2, `AT`), with the ID token, and with no token.

   ```bash
   curl -s -w " [%{http_code}]\n" -H "Authorization: Bearer $AT_ORDERS" \
     http://localhost:8081/api/orders
   curl -s -o /dev/null -w "no scope [%{http_code}]\n" -H "Authorization: Bearer $AT" \
     http://localhost:8081/api/orders
   curl -s -o /dev/null -w "id token [%{http_code}]\n" -H "Authorization: Bearer $IDT" \
     http://localhost:8081/api/orders
   curl -s -o /dev/null -w "none [%{http_code}]\n" http://localhost:8081/api/orders
   ```

3. Optional, over HTTPS: run `https-lab/participant/lab-tunnel.sh api` (you need the class `FRP_TOKEN` from the trainer; do not commit it) and repeat the first call against `https://{px}-api.okta-lab.eeworx.dev/api/orders`. Same answers; the 401 response's `WWW-Authenticate` header now names that public host. Setup detail is in [Day5-setup.md](Day5-setup.md).

**Expected results:**

| Call | HTTP | Why |
|---|---|---|
| Bearer token with `orders:read` in `scp` **and** `permissions` | **200** | Body has `caller`, `department` Sales, `scopes`, `permissions` |
| Token without `permissions` / `orders:read` | **403** | `insufficient_scope`, missing `PERM_orders:read` |
| ID token as Bearer | **401** | Wrong `aud` / not an access token |
| No token | **401** | `invalid_token` / full authentication required |
| Neighbour's token (other issuer) | **401** | Wrong `iss` |

If GET returns 403 with `missing PERM_orders:read`, the token has no `permissions` claim. Add the claim on **your** `{px}-as` (Lab 5.3 step 5), Token Preview, and get a **new** token. Do not point the API at the shared Orders server to "fix" this.

**Stretch:** Node track: protect an Express route with `@okta/jwt-verifier` (`verifyAccessToken(token, '{audience}')`) and check the `permissions` claim (and `claims.scp`). Java track: switch the resource server to opaque-token introspection and compare latency and revocation behaviour.

You do **not** need to run `day05-spa-client` for the core labs. The live trainer SPA is the in-class demo.

### Authorization showcase — live SPA (optional / in-class)

The Orders API also exposes `/api/authz/**`: one endpoint per Spring method-security style, against the same access token. Existing `/api/orders` endpoints are unchanged.

On the live SPA, sign in as Elisha, Parth, and Abhi (or Shwetha) and click the Authorization showcase buttons. Expected 200 / 403 results, the ownership demo, the mobile-channel cap, and the teaching points are in [Day5-authz-showcase.md](Day5-authz-showcase.md).

Quick reminders:

- Elisha (Customers): read-only. Adding `orders:delete` to the Scopes box can satisfy a **scope** rule, but she still cannot DELETE, because she has no `PERM_orders:delete`.
- Parth (Sales): GET and POST succeed; DELETE and admin rules are 403.
- Abhi / Shwetha (FC Admins): all web-channel showcase calls succeed; the list endpoint returns every demo order.
- Vishal (no group): anything that needs a `PERM_*` or role is 403.

---

## Shared-org rules (short)

- Work on **your** `{px}-as` and **your** `{px}-Lab Web App`. Do not edit the shared `default` authorization server, the "Test Auth" server, or the trainer OIDC / Orders / SPA apps.
- Do not create or activate extra users in the shared org (it is at its active-user cap). Use Sam and the existing demo users.
- Never paste tokens, client secrets, private keys, or `FRP_TOKEN` into git or chat.

## Related handout

The one-page PKCE and Event Hook reference lives in [`../handouts/pkce-event-hooks.pdf`](../handouts/pkce-event-hooks.pdf) (not part of this folder).
