# Day 5 setup walkthrough — resource server + SPA

Participant setup for Day 5 (Authentication & OIDC Endpoints). Use this before and during Labs 5.2–5.4. The core lab steps are in [Day5-exercises.md](Day5-exercises.md) and the [README](README.md).

This is a student-facing guide. It does not replace the trainer demo, and it does not include trainer solutions.

---

## 1. Tools and repo

Confirm:

```bash
java -version        # 17 or newer
mvn -v               # 3.9 or newer
node -v              # 18 or newer
git --version
jq --version         # used in Labs 5.2 / 5.3
```

Update the lab checkout (the folder that is actually a git repo — often `okta-lab-samples` or this `okta-lab-examples` repo):

```bash
git pull
ls day05-resource-server day05-spa-client tools/pkce.sh tools/jwt-decode.sh \
   https-lab/participant/lab-tunnel.sh
```

You want **lab-code v1.7.3 or later** (method security on `PERM_*`, channel-specific mobile client). Source `okta-lab.env` from Lab 0.3 so `PX`, `OKTA_DOMAIN`, `AS_ID`, `AUDIENCE`, `WEB_CLIENT_ID`, and `WEB_CLIENT_SECRET` are set. Typical `AUDIENCE` is `api://{px}-labs`.

If Java, Maven, or Node is missing, install with Homebrew (`brew install openjdk@17 maven node`) or your package manager and confirm the versions again.

---

## 2. Shared-org rules

In the shared training org:

| Do | Do not |
|---|---|
| Create scopes, claims, and access policies on **your** `{px}-as` | Add them to the shared `default` authorization server |
| Use **your** `{px}-Lab Web App` and Sam (prefixed username) | Edit the trainer OIDC app, the Lab Orders SPA, or the Orders Mobile app |
| Leave the "Test Auth" server and the Orders API server alone | Point Lab 5.4 at `default` or at the trainer Orders issuer to "make it work" |
| Use existing users (Sam, plus the demo users below if you try the live SPA) | Create or activate extra users (the org is at its active-user cap) |

Never paste access tokens, refresh tokens, client secrets, private keys, or the class tunnel token into git, chat, or public sites. Decode tokens locally with `tools/jwt-decode.sh`.

---

## 3. Live trainer hosts (demo only)

The trainer stack is already up. You can click through it after the demo; you do not need it for Labs 5.2–5.4 (those run against **your** `{px}-as` on localhost).

| Host | Role |
|---|---|
| `https://spa.okta-lab.eeworx.dev/` | Lab Orders SPA (PKCE). Redirect URI is exactly this URL, including the trailing slash. |
| `https://api.okta-lab.eeworx.dev/` | Orders resource server. Audience `api://orders`. Issuer is the **Orders API** authorization server, not `default`. |
| `https://oidc.okta-lab.eeworx.dev/` | Trainer web app on the **default** authorization server. A token from here is the wrong issuer / audience for the Orders API — that 401 is the lesson. |

Health checks: `https://spa.okta-lab.eeworx.dev/healthz` and `https://api.okta-lab.eeworx.dev/healthz` should return 200. `GET https://api.okta-lab.eeworx.dev/api/orders` without a token returns 401.

The Orders API authorization server (trainer demo only) uses audience `api://orders`. Your lab server stays `{px}-as` with audience `api://{px}-labs` (or whatever you set in Lab 1.2).

---

## 4. Demo users and groups

These users are for the **live trainer SPA** and the authorization showcase. Group `permissions` live on **Directory → Groups → Profile**.

| Person | Group | `permissions` | Web channel |
|---|---|---|---|
| **Elisha** | Customers | `orders:read` | GET only |
| **Parth** | **Sales only** (not FC Admins) | `orders:read`, `orders:create` | GET and POST; DELETE **403** |
| **Abhi**, **Shwetha** | FC Admins | `orders:read`, `orders:create`, `orders:delete`, `admin` | GET, POST, and DELETE |
| **Vishal** | none of these groups | no `permissions` claim | `GET /api/orders` is **403** |

Pooja is also in Customers; Govind is in Contractors (`orders:read`).

**Mobile channel** (`?client=mobile` on the SPA): `scp` and `permissions` are capped to `orders:read`, even for an FC Admin. The `groups` claim is **not** capped. See [Day5-authz-showcase.md](Day5-authz-showcase.md).

If you sign in to the trainer SPA as yourself and you are not in one of the groups above, expect the same 403 as Vishal on `GET /api/orders`.

---

## 5. The Lab 5.4 amendment (`PERM_*` vs `SCOPE_*`)

The printed Participant Lab Guide v1.6 says `/api/orders` requires `SCOPE_orders:read`. That was true in earlier code.

Current lab-code (**v1.7.3+**) maps:

- `scp` / `scope` → `SCOPE_<name>`
- custom claim `permissions` → `PERM_<name>`

The filter chain on `/api/orders/**` still requires `SCOPE_orders:read`. The **method** mappings are `@PreAuthorize("hasAuthority('PERM_orders:read')")` (or `create` / `delete`). A token that has `orders:read` in `scp` but no `permissions` claim gets **403**, and the body looks like "insufficient scope" (`missing PERM_orders:read`).

So in Lab 5.3, **before** you start 5.4, add an access-token claim named exactly `permissions` on **your** `{px}-as` (value type Expression, Always, any scope). A simple version that makes GET work for Sam:

```
user.profile.department == "Sales" ? Arrays.flatten("orders:read") : {}
```

Or, if you already have a `{px}-Sales` group:

```
user.isMemberOfGroupName("{px}-Sales") ? Arrays.flatten("orders:read", "orders:create") : Arrays.flatten("orders:read")
```

Token Preview again and confirm `permissions` is present. Then get a **new** Postman (or curl) token. The fix belongs on your `{px}-as`, not on the shared Orders API server.

---

## 6. How the labs fit together

| Lab | You use | Outcome |
|---|---|---|
| 5.1 (optional) | Classic `/api/v1/authn`, Sam, your `{px}-Sales` session rule | A one-time `sessionToken`. Restore the session rule when you finish. |
| 5.2 (core) | `{px}-Lab Web App`, `{px}-as`, PKCE helper | ID, access, and refresh tokens; introspect / revoke / refresh. This access token has **no** `orders:read` and **no** `permissions`. |
| 5.3 (core) | Same app and server; add scope, `department`, **`permissions`**, and a dedicated access policy | A new token with `scp` containing `orders:read` and a `permissions` claim. |
| 5.4 (core) | `day05-resource-server` on `http://localhost:8081` | 200 with the 5.3 token; 403 without `PERM_orders:read`; 401 with an ID token, no token, or a neighbour's issuer. |

Students do not need to run `day05-spa-client` for the core labs. The live SPA is the in-class demo.

---

## 7. Optional HTTPS tunnel

Core labs work on `http://localhost:8081` and Postman's callback. The tunnel is optional in Lab 5.4 step 3.

Ask the trainer for the class `FRP_TOKEN` privately. Do not put it in slides, git, or chat.

```bash
export PX=jd          # your prefix, no dash; 1–12 letters or digits; not "frp"
export FRP_TOKEN      # set this from the value the trainer gives you; do not commit it
# export LAB_DOMAIN=okta-lab.eeworx.dev   # default; usually omit

cd /path/to/okta-lab-examples   # or okta-lab-samples / lab-code, depending on the checkout
./https-lab/participant/lab-tunnel.sh --urls     # print your Okta values
./https-lab/participant/lab-tunnel.sh api        # only the API, local port 8081
```

`lab-tunnel.sh` is bash 3.2 compatible (macOS). It downloads frpc 0.72.0 to `~/.okta-lab/bin` with a pinned checksum.

In the API terminal you already have `OKTA_ISSUER` / `OKTA_AUDIENCE` and `mvn spring-boot:run` on **8081**. Then:

```bash
curl -s -w " [%{http_code}]\n" -H "Authorization: Bearer $AT_ORDERS" \
  https://$PX-api.okta-lab.eeworx.dev/api/orders
```

If you also run the SPA later:

- Your URL is `https://{px}-spa.okta-lab.eeworx.dev/`
- You must add that exact redirect URI (and a Trusted Origin) on **your own** SPA app, and set `CORS_ALLOWED_ORIGINS` on the API. This is not in the core student labs.

---

## 8. Common failures and fixes

| Symptom | Fix |
|---|---|
| `GET /api/orders` is 403, body `insufficient_scope`, missing `PERM_orders:read` | Token has no `permissions` claim. Add the claim on **your** `{px}-as` (section 5), Token Preview, get a **new** token. |
| 401 `iss` / `aud` not valid | `OKTA_ISSUER` or `OKTA_AUDIENCE` does not match the server that minted the token. You use `$OKTA_DOMAIN/oauth2/$AS_ID` and `api://{px}-labs`. The trainer demo API uses the Orders issuer and `api://orders`. |
| 401 with a token from `oidc.okta-lab.eeworx.dev` | Expected: that app uses `default`, not Orders / `{px}-as`. |
| Spring fails to start, "issuer must be https" | `OKTA_DOMAIN` was set without `https://`, or a typo. |
| Bean / OAuth2 autoconfig errors on Boot 4 | Both `spring-boot-starter-oauth2-resource-server` and `spring-boot-starter-oauth2-client` must stay in `pom.xml` (already there). Java 17+ and Maven 3.9+. |
| Port 8080 already in use | The API is **8081**. 8080 is the Day 1 web app. |
| `/api/orders/verified` or `/introspect/orders` is 401 "introspection not configured" | `INTROSPECT_CLIENT_ID` / `INTROSPECT_CLIENT_SECRET` are not set. Student laptops do not need this for core 5.4. |
| Authorize fails with `no_matching_policy` / `access_denied` | Wrong client on the policy, or the new policy is below a catch-all, or a mobile client requested a scope outside its allowlist. |
| Refresh works once, then `invalid_grant` | For a public client, rotation is on: the old refresh token is dead. Use the new one. After revoke, this error is expected. |
| SPA stays on "Not signed in" after redirect | Redirect URI must be exactly `https://spa.okta-lab.eeworx.dev/` (trailing slash). Try a private window, or hit the Switch channel link. |
| Consent screen | Expected the first time `offline_access` is requested. |
| Browser "not connected" page on `{px}-api.okta-lab…` | `lab-tunnel.sh api` is not running, or the API is not on 8081, or `PX` does not match the hostname. |
| `frpc: token in login doesn't match` | Wrong or old `FRP_TOKEN`. Get a fresh value from the trainer. |
| `x509: certificate signed by unknown authority` on the tunnel | Corporate TLS inspection. Set `FRP_CA_FILE` to the proxy CA, or skip the tunnel and stay on localhost. |
| Guide says "trial org: default" for 5.3 / 5.4 | In **this** shared org you must use `{px}-as`, never `default`. |

---

## 9. Optional local API (only if you are not using the shared demo hosts)

Core Lab 5.4 already runs the API locally against **your** issuer. You only need this if you also want to point a local API at the trainer Orders server, and only if the trainer has asked you to.

```bash
cd day05-resource-server
export OKTA_ISSUER=https://{yourOktaDomain}/oauth2/{ordersAuthServerId}
export OKTA_AUDIENCE=api://orders
export CORS_ALLOWED_ORIGINS=https://spa.okta-lab.eeworx.dev
# INTROSPECT_CLIENT_ID / INTROSPECT_CLIENT_SECRET are needed only for /verified and /introspect.
# Do not put them in git or in chat. Without them, /api/orders still works.
mvn spring-boot:run
```

The live SPA redirect is only `https://spa.okta-lab.eeworx.dev/`. A localhost SPA would need a new redirect URI in Okta — do not add one on the trainer SPA app.
