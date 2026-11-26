# OIDC custom claims, permissions and token introspection (trainer examples, v1.7.3)

Three actors: **Okta** (authorization server `default`), the **Orders API** (`day05-resource-server`,
`https://api.okta-lab.eeworx.dev`) and two clients: the server-side **web app** (`day01-spring-web-login`,
`https://oidc.okta-lab.eeworx.dev`) and the browser **SPA** (`day05-spa-client`, `https://spa.okta-lab.eeworx.dev`).

Placeholders: `{yourOktaDomain}`, `{authServerId}` (`default` works in the path), `{apiToken}` (SSWS admin token:
never paste it in chat or commit it), `{groupId}`, `{spaClientId}`, `{introspectClientId}` / `{introspectClientSecret}`.

## 1. Permissions as a group attribute

**Admin console:** Directory > Profile Editor > Groups (the "Okta group" profile) > Add attribute:
data type *string array*, display name `Permissions`, variable name `permissions`.
Then Directory > Groups > *group* > Profile > Edit, and fill in the values.

| Group | permissions |
|---|---|
| Sales | `orders:read`, `orders:create` |
| Customers | `orders:read` |
| Contractors | `orders:read` |
| FC Admins | `orders:read`, `orders:create`, `orders:delete`, `admin` |

**API:**
```bash
H=(-H "Authorization: SSWS {apiToken}" -H "Content-Type: application/json" -H "Accept: application/json")
# add the attribute to the group schema
curl -s "${H[@]}" -X POST https://{yourOktaDomain}/api/v1/meta/schemas/group/default -d '{
  "definitions":{"custom":{"id":"#custom","type":"object","properties":{
    "permissions":{"title":"Permissions","type":"array","items":{"type":"string"},"union":"DISABLE"}}}}}'
# set the values (PUT replaces the whole profile: send name and description too)
curl -s "${H[@]}" -X PUT https://{yourOktaDomain}/api/v1/groups/{groupId} -d '{
  "profile":{"name":"Sales","description":"...","permissions":["orders:read","orders:create"]}}'
```

## 2. Scopes and claims on the authorization server

Security > API > Authorization Servers > `default`.

**Scopes tab:** add `orders:read`, `orders:create`, `orders:delete` (user consent: implicit).
```bash
curl -s "${H[@]}" -X POST https://{yourOktaDomain}/api/v1/authorizationServers/{authServerId}/scopes \
  -d '{"name":"orders:read","description":"Read orders","consent":"IMPLICIT","metadataPublish":"ALL_CLIENTS"}'
```

**Claims tab:** each claim is either an ID token or an access token claim, so you add each one twice where needed.

| Name | Token | Value type | Value | Include |
|---|---|---|---|---|
| `groups` | ID + Access | Groups | Matches regex `.*` | Always, any scope |
| `department` | ID + Access | Expression | `user.department` | Always, any scope |
| `permissions` | **Access** | Expression | see A below | Always, any scope |
| `app_permissions` | **ID** | Expression | same as A | Always, any scope |
| `permissions_static` | ID + Access | Expression | see B below | Always (comparison only) |

**A. From the group attribute (the main example):**
```
Arrays.flatten(user.getGroups({"group.profile.name": {"Sales", "Customers", "Contractors", "FC Admins"}, "operator": "EXACT"}).![profile.permissions])
```
`user.getGroups(...)` returns the user's groups that match the filter; `.![profile.permissions]` projects each group to its
`permissions` attribute (a list of lists); `Arrays.flatten` turns that into one array. The name filter keeps groups that
have no `permissions` value out of the result.

**B. Without a group attribute (conditional expression, like the SAML lab):**
```
Arrays.flatten(user.isMemberOfGroupName("FC Admins") ? {"orders:read","orders:create","orders:delete","admin"} : {},
  user.isMemberOfGroupName("Sales") ? {"orders:read","orders:create"} : {},
  (user.isMemberOfGroupName("Customers") || user.isMemberOfGroupName("Contractors")) ? {"orders:read"} : {})
```
It works the same, but the mapping lives in the claim instead of on the group. Use A as the teaching point.

**C. Token inline hook (when EL is not enough):** the hook (`day06-token-hook`) gets the token claims (including `groups`) and
returns `com.okta.access.patch` operations that add a `permissions` claim, for example after looking them up in your own database.

```bash
curl -s "${H[@]}" -X POST https://{yourOktaDomain}/api/v1/authorizationServers/{authServerId}/claims -d '{
  "name":"groups","status":"ACTIVE","claimType":"RESOURCE","valueType":"GROUPS",
  "group_filter_type":"REGEX","value":".*","alwaysIncludeInToken":true,"conditions":{"scopes":[]}}'
curl -s "${H[@]}" -X POST https://{yourOktaDomain}/api/v1/authorizationServers/{authServerId}/claims -d '{
  "name":"permissions","status":"ACTIVE","claimType":"RESOURCE","valueType":"EXPRESSION",
  "value":"Arrays.flatten(user.getGroups({\"group.profile.name\": {\"Sales\", \"Customers\", \"Contractors\", \"FC Admins\"}, \"operator\": \"EXACT\"}).![profile.permissions])",
  "alwaysIncludeInToken":true,"conditions":{"scopes":[]}}'
# claimType IDENTITY = ID token, RESOURCE = access token
```

**What we found (good teaching points):**
- `permissions` is a **reserved name for ID token claims** ("'permissions' is reserved and cannot be used"). It is fine in the
  access token, which is where an API wants it anyway. The ID token uses `app_permissions`.
- Okta checks only the syntax when you save a claim. If an expression fails while a token is being minted, Okta leaves that
  claim out and writes `user_claim_evaluation_failure` to the System Log; sign-in still works. After a test sign-in, check
  System Log: `eventType eq "app.oauth2.as.token.grant.access_token"` and search for `claim_evaluation`.
  This happened on the isolated **Orders API** server: Elisha is in Customers, that group has `permissions=["orders:read"]`,
  and the access token had `scp` including `orders:read` plus `groups` and `department`, but **no `permissions` claim**.
  Expression A was omitted at mint time. The Orders API's `@PreAuthorize("hasAuthority('PERM_orders:read')")` then returned
  403, and Spring reported it as `insufficient_scope` (easy to confuse with a missing scope). The Orders AS `permissions`
  and `app_permissions` claims use expression B (`isMemberOfGroupName`) plus an `app.clientId` cap for the
  mobile demo client (section 8). Sign out and in again to get a new token; an existing token keeps the old claims.
  The API now returns a JSON body and `WWW-Authenticate` that name the missing authority, e.g. `PERM_orders:read`, and
  list the authorities that were present.
- Custom claims only work on a custom authorization server (`/oauth2/default` or your own), not the org server.
- Token Preview (Authorization server > Token Preview) evaluates claims for any user without signing in. It does not run
  inline hooks.
- In this trial org the client credentials grant is blocked ("NHI Authentication Tokens SKU is not enabled"), so service
  tokens can't be shown here. Introspection still works, because the API app only authenticates to `/v1/introspect`.

Expected access token for a Customers user (Elisha):
```json
{
  "iss": "https://{yourOktaDomain}/oauth2/default",
  "aud": "api://default",
  "cid": "{clientId}",
  "scp": ["openid", "profile", "email", "orders:read"],
  "sub": "elisha.ebenezer@eeworx.dev",
  "groups": ["Everyone", "Customers"],
  "department": "Engineering",
  "permissions": ["orders:read"],
  "permissions_static": ["orders:read"]
}
```
The ID token has `groups`, `department` and `app_permissions` (no `scp`). A FC Admins + Contractors user gets
`orders:read` twice in `permissions`, because duplicates are harmless.

## 3. Code: where each claim is used

**Web app (`day01-spring-web-login`)**
- `/` shows `idTokenClaims`, `userInfoClaims`, `accessTokenClaims` (decoded for display only; the API validates it) and Spring `authorities`.
- `permissionsMapper()` copies the ID token claim `app_permissions` into authorities `PERM_<p>`.
- `/demo` lists them; `/demo/create-order` needs `PERM_orders:create`, `/demo/admin` needs `PERM_admin` (403 otherwise).
- `OKTA_SCOPES=openid,profile,email,orders:read` (trainer.env) makes the access token usable at the API. The default stays
  `openid,profile,email`, so a participant org without the scope does not get `invalid_scope`.

**Orders API (`day05-resource-server`)**
- `jwtConverter()`: `scp` becomes `SCOPE_*` and `permissions` becomes `PERM_*`; `@PreAuthorize("hasAuthority('PERM_orders:create')")` and so on.
- Example 1, **introspection only:** `/introspect/orders` is a separate filter chain using `opaqueToken()` with Okta's
  `/v1/introspect`, so every request is one call to Okta. Inactive means 401. The chain requires `SCOPE_orders:read`
  (from the introspection `scope` field); `PERM_*` is added when the response carries the `permissions` claim. The introspector also checks `aud`, because
  `active: true` alone only says "a valid token from this server", not "a token for this API".
- Example 2, **local JWT plus introspection:** `/api/**` validates the JWT locally (keys from `/v1/keys`; `iss`, `aud`, `exp`).
  `GET /api/orders` uses only that check. `GET /api/orders/verified`, `POST /api/orders` and `DELETE /api/orders/{id}` also
  call introspection (`liveCheck`). The trade-off is speed plus no Okta dependency for reads, and an instant revoke check for
  sensitive calls. Production variant: cache introspection results for 30 to 60 seconds.
- Introspection credentials are the API's own Okta app ("Lab Orders API (introspection client)", API Services, client secret
  Basic): `INTROSPECT_CLIENT_ID` and `INTROSPECT_CLIENT_SECRET` in trainer.env.

**SPA (`day05-spa-client`)** is plain JavaScript Authorization Code + PKCE (no SDK, so every step is visible), with tokens
in `sessionStorage`. The Okta app is *Single-Page Application*, client authentication none, PKCE required, redirect and
sign-out URI `https://spa.okta-lab.eeworx.dev/`. Add Security > API > **Trusted Origins** `https://spa.okta-lab.eeworx.dev`
(CORS + Redirect) so the browser may call `/token` and `/revoke`. The API allows the origin through `CORS_ALLOWED_ORIGINS`.

## 4. Introspection and revoke with curl (Postman equivalent)
```bash
# Is it still active? (the API's own client credentials)
curl -s -u "{introspectClientId}:{introspectClientSecret}" \
  -d "token=$ACCESS_TOKEN" -d token_type_hint=access_token \
  https://{yourOktaDomain}/oauth2/default/v1/introspect | jq
# -> {"active":true,"scope":"openid profile email orders:read","permissions":["orders:read"],"aud":"api://default",...}

# Revoke it (a public SPA client: client_id only; a confidential client: Basic auth)
curl -s -o /dev/null -w '%{http_code}\n' -d client_id={spaClientId} -d "token=$ACCESS_TOKEN" -d token_type_hint=access_token \
  https://{yourOktaDomain}/oauth2/default/v1/revoke          # 200
# introspect again -> {"active":false}
```
Signing out of Okta (end session) ends the browser session; it does **not** make access tokens already issued inactive.
Use `/v1/revoke` for that.

## 5. Demo script (about 15 minutes)

1. **Claims in the web app.** Open `https://oidc.okta-lab.eeworx.dev`, sign in, and compare `idTokenClaims.app_permissions`
   with `accessTokenClaims.permissions`; also look at `groups` and `department`. Open `/demo`, then `/demo/create-order`
   (403 for a Customers user), then add yourself to Sales in Okta, sign out and in again, and it's 200. The token changes
   only at the next sign-in.
2. **Change the group attribute, not the app.** Add `orders:create` to Customers' `permissions`, sign in again, and it appears.
   This is the point of keeping permissions on the group.
3. **SPA, 3 actors.** Open `https://spa.okta-lab.eeworx.dev`, sign in, and show both decoded tokens.
   - `GET /api/orders`: 200, `validatedBy: local JWT`.
   - `GET /introspect/orders`: 200, `validatedBy: Okta introspection only`.
   - `POST /api/orders`: 403 for Customers (no `orders:create`). Show the `WWW-Authenticate: Bearer error="insufficient_scope"` header.
4. **Revoke demo.** Click *Revoke access token*, then:
   - `GET /api/orders`: **still 200**, because the signature, `exp` and `aud` are all still valid. That's the limit of local validation.
   - `GET /api/orders/verified` and `GET /introspect/orders`: **401** `invalid_token` "token is not active".
   - Discussion: short access token lifetimes (60 min in "Allow lab grants"), introspection for sensitive calls, caching.
5. **Wrong audience.** Optionally, call the API with an ID token as the Bearer token: 401 (wrong `aud` and no `scp`).

## 6. Objects created in the trainer org (to undo: DELETE the same URLs)
| Object | Id |
|---|---|
| Group schema attribute `permissions` | `/api/v1/meta/schemas/group/default` (POST with `"permissions": null` to remove) |
| Scopes `orders:read`, `orders:create`, `orders:delete` | `scp1aakbnt7nDFD2v698`, `scp1aakdimfm38mAR698`, `scp1aakbicpomq20C698` |
| Claims (ID) `groups`, `department`, `app_permissions`, `permissions_static` | `ocl1aakeqyvnOVqHw698`, `ocl1aakj6xrGnAqcV698`, `ocl1aakgqpo7zsi1T698`, `ocl1aakhvtgKzWTr1698` |
| Claims (access) `groups`, `department`, `permissions`, `permissions_static` | `ocl1aakjsgvb04597698`, `ocl1aakfmkcBrfFeQ698`, `ocl1aakhvdsYIeIlQ698`, `ocl1aakjpevwMP28c698` |
| App "Lab Orders API (introspection client)", API Services | `0oa1aakbks7rIfkmk698` |
| App "Lab Orders SPA (browser PKCE)", SPA, assigned to Everyone | `0oa1aaksgtqfuJMmc698` |
| Trusted origin `https://spa.okta-lab.eeworx.dev` (CORS + Redirect) | `tos1aakvlt409EQcn698` |
| Access policy rule used by all three clients | "Okta Lab policy" `00p1aa1wh2oMe6LGk698` / "Allow lab grants" `0pr1aa1u1isRHzGQ4698` (Everyone, auth code + client credentials, all scopes, AT 60 min) |
| Staged test user (not activated: org is at its active-user cap) | `claims.tester@eeworx.dev` `00u1aakdi3aAjmsPL698` (Sales) |

Group `permissions` values: Sales `00g1a8osoj32YQByQ698`, Customers `00g1a8nkw4xVVRZKW698`, Contractors `00g1a8of5ancbdP2L698`,
FC Admins `00g1a8lg8rzOTeZ7m698` (values as in section 1).

## 7. Checking the claims before class (Token Preview)

Security > API > Authorization Servers > `default` > **Token Preview**: OAuth/OIDC client *Lab Orders SPA (browser PKCE)*,
grant type *Authorization Code*, user, scopes `openid profile email orders:read` > Preview Token. Expected `permissions`:

| User | Groups | `permissions` (access) / `app_permissions` (ID) |
|---|---|---|
| elisha.ebenezer@eeworx.dev | Customers | `orders:read` |
| parth.dubey@firstcitizens.com | FC Admins, Sales | `orders:read orders:create orders:delete admin` + `orders:read orders:create` |
| Govind.Kalria@firstcitizens.com | FC Admins, Contractors | FC Admins list + `orders:read` |
| Akanksh.BA@firstcitizens.com | (none of the four) | `[]` (the claim is present but empty, or left out) |

Checked from the box on 25 Nov 2026 (no user sign-in possible from there):
- `/v1/introspect` with the API app's credentials: a bogus token gives `200 {"active":false}`; a wrong secret gives 401.
- `/v1/authorize` with the SPA client, PKCE and `orders:read orders:create`: 200 (sign-in page), so the redirect URI and scopes
  are accepted; a foreign redirect URI gives 400.
- `OPTIONS /v1/token` from `https://spa.okta-lab.eeworx.dev`: `access-control-allow-origin` echoes the origin (trusted origin works).
- Orders API run locally against the org: no token 401, garbage JWT 401, `/introspect/orders` with an unknown token 401
  `"Provided token isn't active"` (a real call to Okta), CORS preflight from the SPA origin 200, from another origin 403.
- Web app: the authorize redirect asks for `openid profile email orders:read` with PKCE S256.

## 8. Isolated authorization server ("Orders API", audience `api://orders`)

**Why:** one authorization server per API (or per trust boundary) keeps its scopes, claims, access policies, token lifetimes
and signing keys separate. A token for `api://orders` can't be replayed at another API, and the other way round. A change
to the Orders API's claims or policy can't break other apps. Only the clients you list in its access policy can get tokens
from it. `default` stays as it is, so the trainer web app (`oidc.okta-lab.eeworx.dev`) still uses it.

**Trainer org:**
| Object | Id |
|---|---|
| Authorization server "Orders API", issuer `https://{yourOktaDomain}/oauth2/aus1aar5e2ue7vQNB698`, audience `api://orders` | `aus1aar5e2ue7vQNB698` |
| Scopes `orders:read`, `orders:create`, `orders:delete` | `scp1aar77m0yL3QgQ698`, `scp1aar5fjte4xQAK698`, `scp1aarae5gkbQvtJ698` |
| Access claims `groups`, `department`, `permissions` | `ocl1aarcpd7rwf8b9698`, `ocl1aarbt2bckn5JQ698`, `ocl1aar4u0fpDj53L698` |
| ID claims `groups`, `department`, `app_permissions` | `ocl1aar9yoe4WUqHf698`, `ocl1aar5k4iQuLUts698`, `ocl1aarci1oKAisgd698` |
| Access policy "Mobile - read only" (priority 1, only Orders Mobile (demo)) | `00p1abh35ve4BpHjb698` |
| Rule "Mobile read-only grants" (Everyone, Authorization Code, scopes `openid profile email offline_access orders:read` only, access token 60 min, refresh token unlimited / 7-day sliding window) | `0pr1abh7ee5eK81t6698` |
| Access policy "Orders clients" (priority 2, only the web SPA and the introspection client) | `00p1aarfekg1lFubs698` |
| Rule "Orders lab grants" (Everyone, Authorization Code only — Okta rejects `refresh_token` in the rule's grantTypes; all scopes, access token 60 min, refresh token unlimited / 7-day sliding window) | `0pr1aar5luiNP4K8p698` |
| SPA app "Lab Orders SPA (browser PKCE)": grant types Authorization Code + Refresh Token, `rotation_type` `ROTATE`, leeway 30s | `0oa1aaksgtqfuJMmc698` |
| App "Orders Mobile (demo)", native public PKCE, same redirect `https://spa.okta-lab.eeworx.dev/` plus `com.eeworx.orders:/callback`, assigned to Everyone | `0oa1abh6qd0xDfVR0698` |

**Admin console:** Security > API > Authorization Servers > **Add Authorization Server**: name `Orders API`, audience
`api://orders`. Then on its tabs:
1. **Scopes:** add `orders:read`, `orders:create`, `orders:delete`.
2. **Claims:** add `groups` (Groups, Matches regex `.*`), `department` (`user.department`) and the permissions expression
   from section 2B (`isMemberOfGroupName`; expression A was omitted from minted tokens on this server), as an access token claim `permissions` and an ID token claim `app_permissions`.
   On this server those two claims now also cap the mobile client (see **Channel-specific authorization** below).
3. **Access Policies:** Add Policy "Mobile - read only", priority 1, assigned only to Orders Mobile (demo), with a rule
   that allows Authorization Code and scopes `openid profile email offline_access orders:read` only (requesting
   `orders:create` or `orders:delete` on that client fails policy evaluation). Add Policy "Orders clients", priority 2,
   assigned to *The following clients*: the web SPA (and the API's own app).
   Add Rule: Authorization Code, any user assigned to the app, any scopes. Set the rule's refresh token lifetime
   (unlimited / a 7-day window is fine for the lab).
   Do **not** add `refresh_token` to the rule's `grantTypes`: Okta's API returns `E0000001` and will only accept
   grants such as `authorization_code`, `implicit`, `client_credentials`, `password`, and a few extension grants.
   Refresh tokens are issued when (a) the app has the Refresh Token grant, (b) the rule has a refresh token lifetime,
   and (c) the request includes the built-in `offline_access` scope.
4. **The SPA app:** Applications > Lab Orders SPA (browser PKCE) > General > Grant type: tick *Refresh Token*.
   For a browser / public client Okta requires refresh token rotation (`rotation_type: ROTATE`; leeway 30 seconds
   is a sensible default). Leave the trainer web app (`0oa1aa1tfuezsOtEa698`) on `default` and do not change its
   static refresh-token setting.
5. **Token Preview:** client = the SPA, grant = Authorization Code, a user, scope `openid orders:read offline_access`.

**API (placeholders):**
```bash
H=(-H "Authorization: SSWS {apiToken}" -H "Content-Type: application/json" -H "Accept: application/json")
O=https://{yourOktaDomain}
AS=$(curl -s "${H[@]}" -X POST $O/api/v1/authorizationServers -d '{"name":"Orders API","audiences":["api://orders"]}' | jq -r .id)
for s in read create delete; do curl -s "${H[@]}" -X POST $O/api/v1/authorizationServers/$AS/scopes \
  -d "{\"name\":\"orders:$s\",\"consent\":\"IMPLICIT\",\"metadataPublish\":\"ALL_CLIENTS\"}"; done
curl -s "${H[@]}" -X POST $O/api/v1/authorizationServers/$AS/claims -d '{"name":"permissions","status":"ACTIVE",
  "claimType":"RESOURCE","valueType":"EXPRESSION","alwaysIncludeInToken":true,"conditions":{"scopes":[]},
  "value":"Arrays.flatten(user.getGroups({\"group.profile.name\": {\"Sales\", \"Customers\", \"Contractors\", \"FC Admins\"}, \"operator\": \"EXACT\"}).![profile.permissions])"}'
# ...same for groups (valueType GROUPS, group_filter_type REGEX, value .*), department, app_permissions (claimType IDENTITY)
P=$(curl -s "${H[@]}" -X POST $O/api/v1/authorizationServers/$AS/policies -d '{"type":"OAUTH_AUTHORIZATION_POLICY",
  "status":"ACTIVE","name":"Orders clients","priority":1,"conditions":{"clients":{"include":["{spaClientId}","{introspectClientId}"]}}}' | jq -r .id)
curl -s "${H[@]}" -X POST $O/api/v1/authorizationServers/$AS/policies/$P/rules -d '{"type":"RESOURCE_ACCESS",
  "name":"Orders lab grants","priority":1,"conditions":{"people":{"groups":{"include":["EVERYONE"]}},
  "grantTypes":{"include":["authorization_code"]},"scopes":{"include":["*"]}},
  "actions":{"token":{"accessTokenLifetimeMinutes":60,"refreshTokenLifetimeMinutes":0,"refreshTokenWindowMinutes":10080}}}'
curl -s $O/oauth2/$AS/.well-known/openid-configuration | jq '{issuer, introspection_endpoint, jwks_uri}'
# Enable Refresh Token on the SPA (public client: rotation is required). GET the app, modify, PUT the full object.
#   settings.oauthClient.grant_types += "refresh_token"
#   settings.oauthClient.refresh_token = {"rotation_type":"ROTATE","leeway":30}
# Do not PUT refresh_token onto the policy rule's grantTypes (Okta rejects it). offline_access is a built-in scope.
```

**Channel-specific authorization (v1.7.3):** the same user can get fewer permissions from the mobile client than from the web SPA.

The Orders API `permissions` (access, `ocl1aar4u0fpDj53L698`) and `app_permissions` (ID, `ocl1aarci1oKAisgd698`) claims use this expression (web mapping unchanged; mobile capped to `orders:read`):
```
Arrays.flatten(app.clientId == "0oa1abh6qd0xDfVR0698" ? ((user.isMemberOfGroupName("FC Admins") || user.isMemberOfGroupName("Sales") || user.isMemberOfGroupName("Customers") || user.isMemberOfGroupName("Contractors")) ? {"orders:read"} : {}) : Arrays.flatten(user.isMemberOfGroupName("FC Admins") ? {"orders:read","orders:create","orders:delete","admin"} : {}, user.isMemberOfGroupName("Sales") ? {"orders:read","orders:create"} : {}, (user.isMemberOfGroupName("Customers") || user.isMemberOfGroupName("Contractors")) ? {"orders:read"} : {}))
```
Access-policy rules are allowlists: if the mobile app requests a scope outside its rule, Okta rejects the whole authorize request rather than dropping the extra scope from `scp`. The SPA therefore requests only the read-only scopes on that channel.

**SPA demo:** https://spa.okta-lab.eeworx.dev/?client=mobile (or the in-page "Switch to Mobile (read-only)" link). Sign out and in again after a claim change. On mobile, the access token `cid` is `0oa1abh6qd0xDfVR0698`, `scp` has `orders:read` only, and `permissions` is `["orders:read"]` even for Sales or FC Admins. `GET /api/orders` is 200; `POST /api/orders` and `DELETE` are 403. The web channel (`https://spa.okta-lab.eeworx.dev/`) is unchanged.

**Switching the apps (config only):** in trainer.env set
`ORDERS_ISSUER=https://{yourOktaDomain}/oauth2/{ordersAuthServerId}` and `ORDERS_AUDIENCE=api://orders`, then
`docker compose up -d --build orders-api spa`. The Orders API (`okta.oauth2.issuer=${ORDERS_ISSUER:${OKTA_ISSUER}}`) then
trusts only that issuer's keys and audience, and introspects at `{ORDERS_ISSUER}/v1/introspect`. The SPA's `config.js` uses
`ORDERS_ISSUER` for discovery, authorize, token and revoke. Leave both empty to go back to `default`.

**Demo (10 minutes):**
1. Open `https://{yourOktaDomain}/oauth2/{ordersAuthServerId}/.well-known/openid-configuration` next to `.../oauth2/default/...`:
   different issuer, different `jwks_uri` (separate signing keys).
2. Sign in at `https://oidc.okta-lab.eeworx.dev` (trainer web app, `default`). In `accessTokenClaims`:
   `iss .../oauth2/default`, `aud api://default`.
3. Sign in at `https://spa.okta-lab.eeworx.dev` (SPA, Orders API). Access token: `iss .../oauth2/aus1aar5e2ue7vQNB698`,
   `aud api://orders`, `scp` and `permissions` from this server's own claims. `GET /api/orders` gives 200.
4. **Audience mismatch:** call the API with the web app's access token (copy it from `oidc.okta-lab.eeworx.dev/`):
   ```bash
   curl -i -H "Authorization: Bearer $DEFAULT_AT" https://api.okta-lab.eeworx.dev/api/orders
   # 401  WWW-Authenticate: Bearer error="invalid_token", error_description="...The iss claim is not valid"
   ```
   Spring checks `iss` first, then `aud` ("This aud claim is not equal to the configured audience"). Both fail for a
   `default` token. `/introspect/orders` also answers 401, because this server's `/v1/introspect` doesn't recognise
   another server's token.
5. **Policy isolation:** the trainer web app is not in "Orders clients". Pointing it at this issuer fails after sign-in
   with `no_matching_policy` / `access_denied`.
6. **Refresh tokens (SPA).** `SPA_SCOPES` includes `offline_access`. Sign in at `https://spa.okta-lab.eeworx.dev`
   (if you already had a session from before this was enabled, click Sign in again so the authorize request includes
   `offline_access`; you may see a consent prompt the first time). The result pane should say the refresh token is
   in memory. Then:
   - Click **Refresh tokens**. The SPA posts `grant_type=refresh_token` and `client_id` (no secret, public client)
     to this server's `/v1/token`. You should see a new access token `exp` / `iat`, and a note that the refresh
     token rotated (the previous refresh token is now invalid — that's required for browser clients).
   - Click **Refresh tokens** again: it still works, because the SPA stored the rotated refresh token in memory.
   - Click **Revoke refresh token** (`POST /v1/revoke` with `token_type_hint=refresh_token`), then **Refresh tokens**:
     Okta should return `invalid_grant`. Okta may also revoke access tokens issued with that refresh token —
     `GET /api/orders/verified` can go 401 even though the JWT has not expired. The existing **Revoke access token**
     button is unchanged: after a fresh sign-in, that demo still shows `/api/orders` 200 vs `/verified` 401.
7. **Mobile vs web (channel-specific claims).** Open `https://spa.okta-lab.eeworx.dev/?client=mobile`, sign in as a
   Sales or FC Admins user, and compare the access token with the web channel: `cid` and `permissions` differ;
   GET is 200, create/delete are 403. Switch back to Web (the link signs out) and the same user can create again.

Checked 25 Nov 2026 (local run, mock issuer, ORDERS_AUDIENCE=api://orders): `aud api://orders` 200; `aud api://default`
401 "This aud claim is not equal to the configured audience"; `iss .../oauth2/default` 401 "The iss claim is not valid".
Refresh-token grant, rotation and `offline_access` on the SPA app / Orders API server were configured the same day
from the box (no browser sign-in from there): see the live checks under this section and `CHANGELOG-v1.7.1.md`.
