# Day 5 authorization showcase (v1.8): every `@PreAuthorize` style side by side

The Orders API (`day05-resource-server`) now has a set of extra endpoints under **`/api/authz/**`**. Each one uses a
different Spring method-security style against the **same** access token. The existing endpoints (`/api/orders`,
`/api/orders/verified`, `POST`/`DELETE /api/orders`, `/introspect/orders`) are unchanged.

- **Stack:** Spring Boot **4.1.3** and Spring Security **7.1.3** (Java 17 target), plus okta-spring-boot-starter 3.1.0.
- **`@RequiresPermission`:** a **templated meta-annotation**. This needs Spring Security 6.3 or later, and Security 7.1 has it.
  `@PreAuthorize("hasAuthority('PERM_{value}')")` sits on the annotation. The `AnnotationTemplateExpressionDefaults` bean
  (`authz/AuthzShowcaseConfig.java`) turns `{value}` into the annotation's value, so you don't need an aspect or a custom
  `AuthorizationManager`.
- **Code:** `src/main/java/com/example/orders/authz/`. Tests are in `src/test/java/com/example/orders/AuthzShowcaseTest.java`
  (41 tests, spring-security-test `jwt()`).

## Where the authorities come from

`OrdersApiApplication.jwtConverter()` maps the Okta access token (Orders AS `aus1aar5e2ue7vQNB698`, audience `api://orders`) as follows:

| Token claim | Becomes | Meaning | Example (Abhi) |
|---|---|---|---|
| `scp` | `SCOPE_<scope>` | What the **client** asked for and the access policy allowed | `SCOPE_orders:read` |
| `permissions` (group attribute, Orders AS expression B) | `PERM_<permission>` | What the **user** may do | `PERM_orders:delete`, `PERM_admin` |
| `groups` (**new in v1.8**) | `ROLE_<GROUP>`: upper case, spaces become `_` | Group membership | `ROLE_FC_ADMINS`, `ROLE_EVERYONE` |
| (Spring Security 7 adds this itself) | `FACTOR_BEARER` | How the user authenticated (bearer token) | |

Group → permission mapping (Directory → Groups → Profile → `permissions`, checked against the Day 5 walkthrough):

| Group | `permissions` | Demo users (live) |
|---|---|---|
| Customers | `orders:read` | **Elisha**, Pooja |
| Sales | `orders:read`, `orders:create` | **Parth** |
| FC Admins | `orders:read`, `orders:create`, `orders:delete`, `admin` | **Abhi**, **Shwetha** |
| Contractors | `orders:read` | Govind |
| (none) | no `permissions` claim | Vishal |

**Mobile channel** (`?client=mobile`, client `0oa1abh6qd0xDfVR0698`): `scp` and `permissions` are capped to `orders:read`. The
`groups` claim is **not** capped, so `ROLE_*` stays the same on mobile. That is a teaching point (see talking point 5).

## Endpoints

Every path only needs a valid token at URL level (`anyRequest().authenticated()`), so **method security makes every
decision you see**. On a deny you get `403` with the same JSON shape as the rest of the API, plus the rule and what is missing:

```json
{"error":"insufficient_scope",
 "error_description":"Missing authority PERM_orders:delete. Token authorities: [FACTOR_BEARER, PERM_orders:create, ...]",
 "rule":"hasAuthority('PERM_orders:delete')", "missing":["PERM_orders:delete"], "yourAuthorities":[...]}
```

✅ = 200, ❌ = 403. Users are on the **web** channel with the default SPA scopes `openid profile email orders:read offline_access`.

| # | Endpoint | Annotation | Required | Elisha (Customers) | Parth (Sales) | Abhi / Shwetha (FC Admins) |
|---|---|---|---|---|---|---|
| 0 | `GET /api/authz/whoami` | `@PreAuthorize("isAuthenticated()")` | any valid token | ✅ | ✅ | ✅ |
| 0 | `GET /api/authz` | `@PreAuthorize("isAuthenticated()")` | any valid token. Lists every endpoint and its rule (read by reflection) | ✅ | ✅ | ✅ |
| 1 | `GET /api/authz/scope` | `@PreAuthorize("hasAuthority('SCOPE_orders:read')")` | `SCOPE_orders:read` | ✅ | ✅ | ✅ |
| 2 | `GET /api/authz/permission` | `@PreAuthorize("hasAuthority('PERM_orders:read')")` | `PERM_orders:read` | ✅ | ✅ | ✅ |
| 3a | `GET /api/authz/any` | `@PreAuthorize("hasAnyAuthority('PERM_orders:create', 'PERM_admin')")` | either one | ❌ | ✅ | ✅ |
| 3b | `GET /api/authz/scope-and-permission` | `@PreAuthorize("hasAuthority('SCOPE_orders:read') and hasAuthority('PERM_orders:create')")` | both | ❌ | ✅ | ✅ |
| 3c | `GET /api/authz/scope-or-admin` | `@PreAuthorize("hasAuthority('SCOPE_orders:delete') or hasAuthority('PERM_admin')")` | either one | ❌ (✅ if she adds `orders:delete` to the Scopes box) | ❌ (same) | ✅ |
| 4 | `GET /api/authz/role` | `@PreAuthorize("hasAnyRole('SALES', 'FC_ADMINS')")` | `ROLE_SALES` or `ROLE_FC_ADMINS` | ❌ | ✅ | ✅ |
| 5 | `DELETE /api/authz/orders/{id}` | `@RequiresPermission("orders:delete")` (custom, templated) | `PERM_orders:delete` | ❌ | ❌ | ✅ |
| 6 | `GET /api/authz/admin` | `@IsOrdersAdmin` (plain meta-annotation) | `SCOPE_orders:read` **and** `PERM_admin` | ❌ | ❌ | ✅ |
| 7 | `GET /api/authz/orders/{id}` | `@PreAuthorize("@orderGuard.canView(authentication, #id)")` | owner of the order, or `PERM_admin` | A-1001 ✅, A-2001 ❌ | A-2001 ✅, A-1001 ❌ | any ✅ |
| 8a | `GET /api/authz/orders/{id}/post` | `@PostAuthorize("returnObject.owner.equalsIgnoreCase(authentication.name) or hasAuthority('PERM_admin')")` | owner or `PERM_admin`, checked **after** the method runs | A-2001 ❌ | A-2001 ✅ | ✅ |
| 8b | `GET /api/authz/orders` | `@PreAuthorize(PERM_orders:read)` + `@PostFilter("filterObject.owner... or hasAuthority('PERM_admin')")` | filters the list | 1 order (A-1001) | 1 order (A-2001) | all 4 |
| 9a | `GET /api/authz/secured` | `@Secured("ROLE_FC_ADMINS")` | `ROLE_FC_ADMINS` | ❌ | ❌ | ✅ |
| 9b | `GET /api/authz/roles-allowed` | `@RolesAllowed("FC_ADMINS")` (JSR-250) | `ROLE_FC_ADMINS` | ❌ | ❌ | ✅ |

Demo orders (`authz/OrderGuard.java`, owner = Okta login = token `sub`): `A-1001` Elisha, `A-2001` Parth, `A-3001` Abhi,
`A-3002` Shwetha. To give a participant an order, add a line there.

**Vishal** (no orders group) passes only 0 and 1. Everything that needs a `PERM_*` or role gives 403, and 8b gives 403 too.
**Mobile channel:** 1 and 2 ✅. 3a, 3b, 3c, 5 and 6 ❌ even for Abhi, because `permissions` is capped. 4, 9a and 9b still ✅ for
Parth and Abhi, because roles come from `groups`, which isn't capped. On 7 and 8 only the owner passes (no `PERM_admin` on mobile).

## curl (any shell)

Get an access token: sign in at `https://spa.okta-lab.eeworx.dev`, open DevTools → Console and run
`JSON.parse(sessionStorage.tokens).access_token`. Copy the value into a shell variable and don't paste it anywhere else.

```bash
read -rs AT        # paste the access token, then press Enter (not echoed)
API=https://api.okta-lab.eeworx.dev      # or http://localhost:8081 for a local run
H=(-H "Authorization: Bearer $AT")

curl -s "${H[@]}" $API/api/authz/whoami | jq                 # scopes / permissions / roles you have
curl -s "${H[@]}" $API/api/authz | jq '.endpoints[]'         # every endpoint + its rule
for p in scope permission any scope-and-permission scope-or-admin role admin secured roles-allowed \
         orders/A-1001 orders/A-2001/post orders; do
  printf "%-22s " "$p"; curl -s -o /dev/null -w "%{http_code}\n" "${H[@]}" $API/api/authz/$p
done
curl -s -X DELETE "${H[@]}" $API/api/authz/orders/A-1001 | jq   # @RequiresPermission("orders:delete")
curl -s "${H[@]}" $API/api/authz/admin | jq .error_description  # see which authority is missing
```

The SPA has an **Authorization showcase** row of buttons for every endpoint (v1.8 `index.html`). It shows status 200 or 403 and the error.

## Trainer talking points

1. **URL rules vs method rules.** `/api/orders/**` is protected in the filter chain (`hasAuthority("SCOPE_orders:read")`) and
   **again** on the method (`PERM_*`). `/api/authz/**` has only `authenticated()` in the chain, so the annotation does all the work.
   The filter chain is coarse; method security sits next to the business logic.
2. **Scope ≠ permission.** A scope is what the *client* asked for and the policy allowed. A permission is what the *user* may
   do. Demo 3c: Elisha types `orders:delete` into the Scopes box, signs in again, and `/scope-or-admin` turns 200, because the
   "Orders lab grants" rule allows all scopes. Yet she still can't `DELETE` (5), because she has no `PERM_orders:delete`.
   Never authorize a user action on scope alone.
3. **`hasAuthority` vs `hasRole`.** `hasRole('FC_ADMINS')` checks `ROLE_FC_ADMINS`, because the prefix is added for you.
   `hasAuthority` takes the exact string. `@Secured` needs the full `ROLE_` name. `@RolesAllowed` adds the prefix like `hasRole`.
   `@Secured` and `@RolesAllowed` only work when `@EnableMethodSecurity(securedEnabled = true, jsr250Enabled = true)` is set,
   and they can't express AND/OR or method arguments. That is why `@PreAuthorize` is the default.
4. **Custom annotations.** `@IsOrdersAdmin` is a fixed meta-annotation and needs nothing extra. `@RequiresPermission("orders:delete")`
   is *parameterised*. It works only because of the `AnnotationTemplateExpressionDefaults` bean. Remove that bean and the check
   always fails, which is safe. The annotation names the business permission and hides the SpEL.
5. **Roles from groups vs permissions from claims.** The mobile client caps `permissions` to `orders:read` (via `app.clientId`), but
   `groups` isn't capped. So Abhi on mobile still passes `/role`, `/secured` and `/roles-allowed`, but not
   `DELETE /orders/{id}` (`@RequiresPermission`) or `/admin`. Check it live with `/api/authz/whoami` on `?client=mobile`. Group-name roles are coarse and leak across channels. A per-app permission claim is what you can shape.
6. **Bean checks for business rules.** `@orderGuard.canView(authentication, #id)` reads the `id` path variable (`#id`) and compares the
   order owner with `authentication.name`, which is the token `sub`, i.e. the Okta login. That is resource-level authorization, and Okta
   can't do it for you. Keep such rules in a testable Java bean, not in a long SpEL string.
7. **`@PostAuthorize` runs the method first.** The log shows "method body ran" even when the caller gets 403, so never use it on
   methods with side effects. `@PostFilter` quietly drops rows (no 403), which is good for list endpoints but needs a mutable collection.
8. **Every 403 says why.** `error_description` names the missing authority, and `WWW-Authenticate: Bearer error="insufficient_scope"`
   follows RFC 6750. `GET /api/authz/whoami` shows students exactly what their token gives them.

## Run it

```bash
cd day05-resource-server
mvn -q test                                  # 41 tests, no Okta calls (spring-security-test jwt())
export ORDERS_ISSUER=https://trial-9871328.okta.com/oauth2/aus1aar5e2ue7vQNB698
export ORDERS_AUDIENCE=api://orders
mvn spring-boot:run                          # http://localhost:8081, then use the curl block above with API=http://localhost:8081
```

`POST`/`DELETE /api/orders` and `/introspect/**` still need `INTROSPECT_CLIENT_ID`/`INTROSPECT_CLIENT_SECRET`, as before.
The `/api/authz/**` endpoints are local-JWT only and need no secret.
