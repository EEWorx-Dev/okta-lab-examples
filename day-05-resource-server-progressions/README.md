# Day 5: Okta resource server, step by step

This folder builds the Day 5 **orders API** (the resource server behind the SPA) one small commit at a time,
so you can see exactly what each piece of Spring Security and Okta configuration adds.
The finished result mirrors [`../day05-resource-server`](../day05-resource-server): same package (`com.example.orders`),
same port (`8081`), same environment variables.

**Stack:** Spring Boot 4.1.3, Spring Security 7.1.x, Java 17+, Maven 3.9+.

> This README grows with the code. At this commit it covers **Steps 01 to 11**.

## How to follow along

Every step is one commit on the `day05-progressions` branch, and each commit message starts with `Step NN:`.

```bash
git clone https://github.com/EEWorx-Dev/okta-lab-examples.git
cd okta-lab-examples
git checkout day05-progressions
git log --oneline --reverse -- day-05-resource-server-progressions   # one line per step

# Jump to a step (detached HEAD) by its message, no SHA needed:
git checkout $(git log day05-progressions --format=%h --grep='^Step 04:')
cd day-05-resource-server-progressions && mvn verify

# What changed in one step, or between two steps:
git show <sha> -- day-05-resource-server-progressions
git diff <shaOfStep03> <shaOfStep05> -- day-05-resource-server-progressions

git checkout day05-progressions   # back to the latest step
```

On GitHub, open any commit to see its diff, or compare two steps with
`https://github.com/EEWorx-Dev/okta-lab-examples/compare/<a>...<b>` (for example `<shaOfStep03>...<shaOfStep04>`).

**Run any step:** `mvn spring-boot:run` (or `mvn package && java -jar target/*.jar`) from this folder.
**Test any step:** `mvn verify`. Every step compiles and its tests pass, and none of the tests call Okta.

## Steps at a glance

| Step | What you learn | Files touched | Try it | Expected |
|---|---|---|---|---|
| [01](#step-01-plain-spring-boot-orders-api) | A plain REST API with no security | `pom.xml`, `OrdersController`, `OrderStore`, `Order`, `application.properties` | `curl -i localhost:8081/api/orders` | `200` for everyone, even `DELETE` |
| [02](#step-02-add-spring-security) | What the security starter does by default, then your own `SecurityFilterChain` | `pom.xml`, `SecurityConfig` (new), `OrdersApiTest` | `curl -i localhost:8081/api/orders` | `401` (`WWW-Authenticate: Basic`); `/healthz` still `200` |
| [03](#step-03-okta-resource-server-jwt-validation) | Validate Okta access tokens locally: signature, `iss`, `aud`, `exp` | `pom.xml`, `application.properties`, `SecurityConfig`, `OrdersApiTest` | `curl -i -H "Authorization: Bearer $TOKEN" localhost:8081/api/orders` | `200` with a token for `api://orders`; `401 invalid_token` otherwise |
| [04](#step-04-scope-based-url-authorization) | `SCOPE_*` authorities and per-method URL rules | `SecurityConfig`, `OrdersApiTest` | `curl -i -X DELETE -H "Authorization: Bearer $TOKEN" localhost:8081/api/orders/A-1001` | `403 insufficient_scope` unless the token has `orders:delete` |
| [05](#step-05-map-groups-and-permissions-to-authorities) | A custom `JwtAuthenticationConverter`: `groups` to `ROLE_*`, `permissions` to `PERM_*` | `OktaAuthorities` (new), `SecurityConfig`, `DemoUsers` (test), `OktaAuthoritiesTest` (new), `OrdersApiTest` | `DELETE /api/orders/A-1001` as Elisha, then as Abhi | Elisha `403` (even with `orders:delete` in `scp`); Abhi `204` |
| [06](#step-06-method-security-preauthorize-secured-rolesallowed) | `@EnableMethodSecurity`, `@PreAuthorize` (`hasAuthority`, `hasAnyAuthority`, `and`/`or`, `hasAnyRole`), `@Secured`, `@RolesAllowed` | `SecurityConfig`, `OrdersController`, `authz/AuthzController` (new), `AuthzVariantsTest` (new) | `curl -i -H "Authorization: Bearer $TOKEN" localhost:8081/api/authz/role` | Parth/Abhi `200`, Elisha `403` |
| [07](#step-07-custom-meta-annotations) | Your own annotations: `@RequiresPermission("orders:delete")` (templated) and `@IsOrdersAdmin` | `authz/RequiresPermission`, `authz/IsOrdersAdmin`, `authz/AuthzConfig` (new), `authz/AuthzController`, `AuthzVariantsTest` | `curl -i -X DELETE -H "Authorization: Bearer $TOKEN" localhost:8081/api/authz/orders/A-1001` | Abhi `200`, Parth `403` |
| [08](#step-08-ownership-and-data-filtering) | Ownership rules with a bean (`@orderGuard`), `@PostAuthorize`, `@PostFilter` | `authz/OrderGuard`, `authz/DemoOrder` (new), `authz/AuthzController`, `OwnershipTest` (new) | `curl -H "Authorization: Bearer $TOKEN" localhost:8081/api/authz/orders` | Elisha sees only `A-1001`, Parth only `A-2001`, Abhi all 4 |
| [09](#step-09-cors-for-the-spa-and-whoami) | CORS for a browser SPA (`CORS_ALLOWED_ORIGINS`) and a `/whoami` debug endpoint | `SecurityConfig`, `application.properties`, `WhoAmIController` (new), `CorsAndWhoAmITest` (new) | `curl -i -X OPTIONS -H 'Origin: http://localhost:8085' -H 'Access-Control-Request-Method: GET' localhost:8081/api/orders` | `200` with `Access-Control-Allow-Origin` for a listed origin; `403` for others |
| [10](#step-10-token-introspection) | Ask Okta on every call (`/v1/introspect`) so revoked tokens fail at once; two filter chains | `IntrospectionConfig`, `IntrospectionController` (new), `SecurityConfig` (`@Order(2)`), `application.properties`, `IntrospectionTest` (new) | `curl -i -H "Authorization: Bearer $TOKEN" localhost:8081/introspect/orders` | `200` (`validatedBy: Okta introspection only`); after revoking the token: `401` |
| [11](#step-11-tests-the-authorization-matrix) | Test authorization as a table with `spring-security-test` `jwt()` | `AuthorizationMatrixTest` (new), README | `mvn verify` | 89 tests, 0 failures, no Okta calls |

## Step 01: Plain Spring Boot orders API

**Goal:** start from an API with no security at all, so every later step has something to protect.

- `GET /api/orders` lists orders from an in-memory store (seeded with `A-1001`).
- `POST /api/orders` with `{"item":"Pen","total":2.5}` creates one, `201`.
- `DELETE /api/orders/{id}` deletes one, `204`, or `404` if it doesn't exist.
- `GET /healthz` is a health check.
- `createdBy` is `anonymous`: nobody is signed in yet. The controller takes a `java.security.Principal`, which
  stays `null` until Step 03 fills it from the Okta token.

**Try it**

```bash
mvn spring-boot:run
curl -i localhost:8081/healthz
curl -i localhost:8081/api/orders
curl -i -X POST localhost:8081/api/orders -H 'Content-Type: application/json' -d '{"item":"Pen","total":2.5}'
curl -i -X DELETE localhost:8081/api/orders/A-1001
```

**Expected:** all four succeed for anyone. That's the problem the rest of the tutorial fixes.

**Test:** `OrdersApiTest` checks that `/healthz` and full create/read/delete work with no credentials.

## Step 02: Add Spring Security

**Goal:** see what `spring-boot-starter-security` does by itself, then take control with a `SecurityFilterChain`.

**A. Just the dependency (try it before you look at `SecurityConfig`).** Comment out the `@Bean` in `SecurityConfig`
and restart. Spring Boot now:

- locks **every** URL, including `/healthz`;
- creates one in-memory user called `user` and prints its password at startup:
  `Using generated security password: 3f6c…` (a new one each run, for development only);
- sends a browser to a generated `/login` form (`302`), and gives curl `401` with `WWW-Authenticate: Basic`.

```bash
curl -i localhost:8081/healthz                       # 401: even health is locked
curl -i -u user:<password-from-log> localhost:8081/api/orders   # 200
```

**B. Our own `SecurityFilterChain`.** Declaring the bean replaces Boot's default chain:

```java
http.authorizeHttpRequests(auth -> auth
        .requestMatchers("/healthz").permitAll()
        .anyRequest().authenticated())
    .httpBasic(Customizer.withDefaults())                     // temporary, until Step 03
    .sessionManagement(s -> s.sessionCreationPolicy(STATELESS))
    .csrf(csrf -> csrf.disable());
```

- Rules are checked **top to bottom** and the first match wins, so put specific matchers before `anyRequest()`.
- `STATELESS` and no CSRF: an API that never sets a session cookie can't be attacked with cross-site request forgery.
  Browser apps that use cookies (Day 1 web login) must keep CSRF on.

**Try it**

```bash
curl -i localhost:8081/healthz       # 200
curl -i localhost:8081/api/orders    # 401, WWW-Authenticate: Basic realm="Realm"
curl -i -u user:<password-from-log> localhost:8081/api/orders   # 200
```

**Test:** `OrdersApiTest` uses a fixed test user (`spring.security.user.*`) and the `httpBasic()` post-processor from
`spring-security-test`: no credentials or a wrong password is `401`, the right one is `200`, and `createdBy` is now the login name.

## Step 03: Okta resource server (JWT validation)

**Goal:** accept only access tokens that **your** Okta authorization server issued **for this API**.

**Dependencies:** `spring-boot-starter-oauth2-resource-server` only. Don't add `okta-spring-boot-starter` 3.x (built for Boot 3, it breaks on Boot 4)
and you don't need `spring-boot-starter-oauth2-client` for an API. `SecurityConfig` declares the `JwtDecoder` bean itself.

**Configuration** (`application.properties`), with environment variables and no secrets:

```properties
spring.security.oauth2.resourceserver.jwt.issuer-uri=${ORDERS_ISSUER:${OKTA_ISSUER:https://{yourOktaDomain}/oauth2/default}}
spring.security.oauth2.resourceserver.jwt.audiences=${ORDERS_AUDIENCE:${OKTA_AUDIENCE:api://default}}
```

```bash
export ORDERS_ISSUER=https://{yourOktaDomain}/oauth2/{ordersAuthServerId}
export ORDERS_AUDIENCE=api://orders
```

**Security chain:** `httpBasic()` is replaced by `oauth2ResourceServer(o -> o.jwt(withDefaults()))`, and all of `/api/**`
needs a valid token. The `JwtDecoder` bean in `SecurityConfig` (issuer + audience validators) checks, for every request:

| Check | Fails with |
|---|---|
| Signature, against the keys at `{issuer}/v1/keys` (cached) | `401 invalid_token` |
| `iss` equals `spring.security.oauth2.resourceserver.jwt.issuer-uri` exactly | `401 invalid_token` |
| `aud` contains `spring.security.oauth2.resourceserver.jwt.audiences` | `401 invalid_token` ("The aud claim is not valid") |
| `exp` / `nbf`, with 60 seconds of clock skew | `401 invalid_token` ("Jwt expired at …") |

Nothing here calls Okta per request. That's fast, but it also means a **revoked** token keeps working until it
expires (Step 10 shows introspection, which closes that gap).

Things to notice:

- The generated `user` password is gone. Once a `JwtDecoder` exists, Boot stops creating the in-memory user.
- The decoder reads `{issuer}/.well-known/openid-configuration` on the **first token**, not at startup (it is wrapped in a
  `SupplierJwtDecoder`). A wrong issuer therefore shows up as a `401`/`5xx` on the first call: set `ORDERS_ISSUER` before `mvn spring-boot:run`.
- Spring Security 7 adds `resource_metadata="…/.well-known/oauth-protected-resource"` to the `WWW-Authenticate` header (RFC 9728).
- `createdBy` is now the token's `sub`, which is the user's Okta login on a custom authorization server.

**Get a token to try it:** sign in to the Day 5 SPA and copy the access token from the token panel, or use the
Okta CLI or Postman with your SPA client (Authorization Code + PKCE).

```bash
curl -i localhost:8081/api/orders                                       # 401, WWW-Authenticate: Bearer
curl -i -H "Authorization: Bearer abc" localhost:8081/api/orders        # 401 invalid_token, Malformed token
curl -i -H "Authorization: Bearer $TOKEN" localhost:8081/api/orders     # 200
```

Try an ID token instead of the access token, or a token from another authorization server: `401`, because `aud` or `iss` doesn't match.

**Test:** `ApplicationStartupTest` starts the real app (real `JwtDecoder` bean, random port) and checks `/healthz` = 200 and `/api/orders` = 401 over HTTP. The other tests replace the `JwtDecoder` with a `@MockitoBean`, and `jwt()` supplies the token, so no test calls Okta.
The tests cover no token (`401 Bearer`), a rejected token (`401 invalid_token`), and a valid token (`200`, with `createdBy` set to `sub`).

## Step 04: Scope-based URL authorization

**Goal:** a valid token isn't enough. The token must also carry the **scope** for what it's trying to do.

Okta puts granted scopes in the access token's `scp` claim (a JSON array). Spring maps each one to an authority
called `SCOPE_<scope>`, so `"scp": ["openid","orders:read"]` becomes `SCOPE_openid` and `SCOPE_orders:read`.

```java
.requestMatchers(HttpMethod.GET,    "/api/orders/**").hasAuthority("SCOPE_orders:read")
.requestMatchers(HttpMethod.POST,   "/api/orders/**").hasAuthority("SCOPE_orders:create")
.requestMatchers(HttpMethod.DELETE, "/api/orders/**").hasAuthority("SCOPE_orders:delete")
.requestMatchers("/api/**").authenticated()
```

- A missing scope gives `403` with `WWW-Authenticate: Bearer error="insufficient_scope"`. `401` means "who are you?"
  and `403` means "I know you, but no".
- Ask for the scopes when you sign in. In the SPA, put `openid profile email orders:read orders:create` in the Scopes box.
- **Scopes describe what the client app may do, not what the user may do.** Okta grants any scope the access policy
  rule allows **for that client**, to **every** user. If the rule says "any scopes", Elisha (a Customer) can ask for
  `orders:delete` and get it. Locking the rule down to an explicit list stops scopes nobody should request, but it still
  doesn't separate one user from another. Step 05 adds the per-user part.

**Try it** with tokens that have different scopes:

```bash
curl -i -H "Authorization: Bearer $READ_TOKEN" localhost:8081/api/orders                 # 200
curl -i -X DELETE -H "Authorization: Bearer $READ_TOKEN" localhost:8081/api/orders/A-1001 # 403 insufficient_scope
```

**Test:** a small `token(String... scopes)` helper builds Okta-style tokens with a `scp` array. The tests show that
`orders:read` can only read, and that each HTTP method needs its own scope.

## Step 05: Map groups and permissions to authorities

**Goal:** decide per **user**, not just per client. Step 04 showed that scopes come from the client.
The user's rights come from their Okta groups.

**Okta side** (once per org; see the table at the end):

- Each group has a string-array profile attribute `permissions`.
- The authorization server has two **access token** claims: `groups` (a groups filter) and `permissions` (an expression that
  flattens the `permissions` attribute of the user's groups).

| Group | `permissions` |
|---|---|
| Customers | `orders:read` |
| Sales | `orders:read`, `orders:create` |
| FC Admins | `orders:read`, `orders:create`, `orders:delete`, `admin` |

**App side:** `OktaAuthorities.jwtConverter()` replaces the default converter, which only maps scopes:

| Claim | Example | Authorities |
|---|---|---|
| `scp` (or `scope`) | `["openid","orders:read"]` | `SCOPE_openid`, `SCOPE_orders:read` |
| `permissions` | `["orders:read","admin"]` | `PERM_orders:read`, `PERM_admin` |
| `groups` | `["Everyone","FC Admins"]` | `ROLE_EVERYONE`, `ROLE_FC_ADMINS` (upper case, non-alphanumerics become `_`) |

Spring Security 7 also adds `FACTOR_BEARER` to every bearer-token login. It records *how* the caller authenticated.

The URL rules now need **both** the scope and the permission:

```java
static AuthorizationManager<RequestAuthorizationContext> scopeAndPermission(String scope, String permission) {
    return AuthorizationManagers.allOf(hasAuthority("SCOPE_" + scope), hasAuthority("PERM_" + permission));
}
.requestMatchers(HttpMethod.DELETE, "/api/orders/**").access(scopeAndPermission("orders:delete", "orders:delete"))
.oauth2ResourceServer(o -> o.jwt(jwt -> jwt.jwtAuthenticationConverter(OktaAuthorities.jwtConverter())))
```

**Result**, with every orders scope requested:

| User (group) | GET | POST | DELETE |
|---|---|---|---|
| Elisha (Customers) | 200 | 403 | 403 |
| Parth (Sales) | 200 | 201 | 403 |
| Abhi / Shwetha (FC Admins) | 200 | 201 | 204 |
| Vishal (no orders group) | 403 | 403 | 403 |

**Try it:** sign in to the SPA as Elisha with `orders:delete` in the Scopes box. The token *has* `orders:delete` in `scp`,
but `DELETE` is still `403` because `permissions` doesn't include it.

**Tests:** `OktaAuthoritiesTest` is a plain unit test of the mapping. The test helper `DemoUsers` builds tokens for the demo
users and runs them through the **real** converter (`jwt().authorities(OktaAuthorities.jwtConverter()…)`), so the tests check
the same mapping production uses. `OrdersApiTest` checks the table above, plus "has the permission but not the scope" giving `403`.

## Step 06: Method security (`@PreAuthorize`, `@Secured`, `@RolesAllowed`)

**Goal:** put authorization next to the code it protects, and learn the different styles.

`@EnableMethodSecurity(securedEnabled = true, jsr250Enabled = true)` on `SecurityConfig` turns on `@PreAuthorize`/`@PostAuthorize`
(always), `@Secured` and `@RolesAllowed`. The work is now split into two layers:

- **URL rules** (filter chain): the coarse "did the client get the scope?" check, as in Step 04.
- **Method rules** (`OrdersController`): the per-user check, `@PreAuthorize("hasAuthority('PERM_orders:delete')")`.

`/api/authz/**` (`authz/AuthzController`) shows every style side by side:

| Endpoint | Rule | 200 for | 403 for |
|---|---|---|---|
| `/api/authz/scope` | `hasAuthority('SCOPE_orders:read')` | any user whose client asked for `orders:read` (even Vishal) | tokens without the scope |
| `/api/authz/permission` | `hasAuthority('PERM_orders:read')` | Elisha, Parth, Abhi | Vishal |
| `/api/authz/any` | `hasAnyAuthority('PERM_orders:create','PERM_admin')` | Parth, Abhi | Elisha |
| `/api/authz/scope-and-permission` | `hasAuthority('SCOPE_orders:create') and hasAuthority('PERM_orders:create')` | Parth | Elisha, Abhi on mobile |
| `/api/authz/scope-or-admin` | `hasAuthority('SCOPE_orders:delete') or hasAuthority('PERM_admin')` | a token with `orders:delete`, or any admin | Parth via a read-only client |
| `/api/authz/role` | `hasAnyRole('SALES','FC_ADMINS')` | Parth, Abhi (also on mobile: groups aren't capped) | Elisha |
| `/api/authz/secured` | `@Secured("ROLE_FC_ADMINS")` | Abhi, Shwetha | Parth |
| `/api/authz/roles-allowed` | `@RolesAllowed("FC_ADMINS")` | Abhi, Shwetha | Elisha |

Things to notice:

- `hasRole('X')` and `@RolesAllowed("X")` add `ROLE_` for you. `hasAuthority` and `@Secured` take the full name.
- `@Secured` and `@RolesAllowed` can't do `and`/`or` or look at arguments. Use `@PreAuthorize` when you need that.
- A method-security denial gives the same `403 insufficient_scope` as a URL rule. The `AccessDeniedException` is
  thrown inside the controller, and the resource server's `BearerTokenAccessDeniedHandler` writes the response.

**Try it:** `curl -i -H "Authorization: Bearer $TOKEN" localhost:8081/api/authz/role` as Parth (`200`), then as Elisha (`403`).

**Test:** `AuthzVariantsTest` has one test per style, with both an allowed and a denied caller.

## Step 07: Custom meta-annotations

**Goal:** stop copy-pasting SpEL strings. Give the rule a name.

**Plain meta-annotation:** put `@PreAuthorize` on your own annotation.

```java
@Target({METHOD, TYPE}) @Retention(RUNTIME)
@PreAuthorize("hasAuthority('SCOPE_orders:read') and hasAuthority('PERM_admin')")
public @interface IsOrdersAdmin { }

@GetMapping("/admin") @IsOrdersAdmin
public Map<String, Object> admin(Authentication auth) { … }
```

**Templated meta-annotation:** a parameter goes into the expression.

```java
@PreAuthorize("hasAuthority('PERM_{value}')")
public @interface RequiresPermission { String value(); }

@DeleteMapping("/orders/{id}") @RequiresPermission("orders:delete")   // becomes hasAuthority('PERM_orders:delete')
```

- `{value}` is replaced **before** the SpEL is parsed. Watch the quotes: the template supplies `'…'` around the value.
- **Spring Security 7 resolves templates by default.** On 6.3 to 6.5 you must publish an `AnnotationTemplateExpressionDefaults`
  bean, or the placeholder stays as-is and every call gets `403`. We publish it anyway (`authz/AuthzConfig`, as a `static`
  `@Bean`) so the code works on both versions.
- A typo in a placeholder (`{valu}`) isn't reported. The check just fails with `403` for everyone, so test your annotations.

| Endpoint | Annotation | 200 for | 403 for |
|---|---|---|---|
| `DELETE /api/authz/orders/{id}` | `@RequiresPermission("orders:delete")` | Abhi, Shwetha | Parth, Abhi on mobile |
| `GET /api/authz/admin` | `@IsOrdersAdmin` | Abhi, Shwetha | Parth, Abhi on mobile (permissions capped) |

The `DELETE` endpoint only reports `wouldDelete`. The real delete is still `/api/orders/{id}`.

**Test:** `AuthzVariantsTest` gains `templatedMetaAnnotation` and `plainMetaAnnotation`.

## Step 08: Ownership and data filtering

**Goal:** "may this user see **this** order?" Roles and permissions can't answer that. The data can.

Demo orders (`authz/OrderGuard`), with each owner being the user's Okta login, which is the token's `sub`:

| Order | Owner |
|---|---|
| `A-1001` | Elisha |
| `A-2001` | Parth |
| `A-3001` | Abhi |
| `A-3002` | Shwetha |

Three techniques:

```java
// 1. A Spring bean inside the rule, with the method argument #id. Runs BEFORE the method.
@GetMapping("/orders/{id}")
@PreAuthorize("@orderGuard.canView(authentication, #id)")

// 2. Runs AFTER the method and checks what it returned.
@GetMapping("/orders/{id}/post")
@PostAuthorize("returnObject.owner().equalsIgnoreCase(authentication.name) or hasAuthority('PERM_admin')")

// 3. Filters a returned collection element by element.
@GetMapping("/orders")
@PreAuthorize("hasAuthority('PERM_orders:read')")
@PostFilter("filterObject.owner().equalsIgnoreCase(authentication.name) or hasAuthority('PERM_admin')")
```

| Call | Elisha | Parth | Abhi | Abhi on mobile | Vishal |
|---|---|---|---|---|---|
| `GET /api/authz/orders/A-1001` | 200 (owner) | 403 | 200 (admin) | 403 (no `PERM_admin` on mobile) | 403 |
| `GET /api/authz/orders/NOPE` | 403 | 403 | 404 | 403 | 403 |
| `GET /api/authz/orders/A-2001/post` | 403 | 200 | 200 | 403 | 403 |
| `GET /api/authz/orders` | `[A-1001]` | `[A-2001]` | all 4 | `[A-3001]` | 403 |

Things to notice:

- Keep the business rule in plain Java (`OrderGuard.canView`), where it's readable and unit-testable, instead of a long SpEL string.
- Non-admins get `403`, not `404`, for an id that doesn't exist, so they can't probe which ids exist.
- `@PostAuthorize` **runs the method first**. Don't use it on methods with side effects (writes, emails).
- `@PostFilter` needs a **mutable** collection and filters in memory. For large tables, filter in the query instead.
- `#id` works because Spring Boot compiles with `-parameters`.

**Test:** `OwnershipTest` covers the table above.

## Step 09: CORS for the SPA, and `/whoami`

**Goal:** let the Day 5 SPA, which runs on a *different origin*, call the API from the browser.

The browser sends a **preflight** `OPTIONS` before a cross-origin call that has an `Authorization` header. The preflight
**carries no token**, so CORS must be answered before authentication. `http.cors(withDefaults())` puts Spring's `CorsFilter`
in front and uses the `CorsConfigurationSource` bean:

```bash
export CORS_ALLOWED_ORIGINS=http://localhost:8085            # local SPA
# or https://{px}-spa.okta-lab.eeworx.dev, comma-separated for several
```

| Setting | Value | Why |
|---|---|---|
| Allowed origins | `CORS_ALLOWED_ORIGINS` (empty means none) | exact origins only; never `*` with credentials |
| Methods | `GET, POST, DELETE, OPTIONS` | what the SPA uses |
| Request headers | `Authorization, Content-Type` | the bearer token and the JSON body |
| Exposed headers | `WWW-Authenticate` | so the SPA can show `insufficient_scope` details |
| Max age | `3600` seconds | the browser caches the preflight |

CORS is a **browser** rule. curl, Postman and server-to-server calls ignore it, and it's not an access control:
the token checks still apply.

**`GET /whoami`** returns the caller's name, the `SCOPE_*`/`PERM_*`/`ROLE_*` authorities, and the claims behind them
(`iss`, `aud`, `cid`, `scp`, `permissions`, `groups`, `exp`). Use it when a user says "why am I getting 403?".

**Try it**

```bash
CORS_ALLOWED_ORIGINS=http://localhost:8085 mvn spring-boot:run
curl -i -X OPTIONS -H 'Origin: http://localhost:8085' -H 'Access-Control-Request-Method: GET' \
     -H 'Access-Control-Request-Headers: authorization' localhost:8081/api/orders     # 200 + Access-Control-Allow-Origin
curl -i -X OPTIONS -H 'Origin: https://evil.example' -H 'Access-Control-Request-Method: GET' localhost:8081/api/orders  # 403
curl -s -H "Authorization: Bearer $TOKEN" localhost:8081/whoami | jq
```

In the SPA, set `apiBase` to `http://localhost:8081` in `site/config.js` and serve it on port 8085.

**Test:** `CorsAndWhoAmITest` checks that the preflight works without a token, that another origin is rejected, that CORS
headers appear on `200` and `401` responses, and what `/whoami` returns for Abhi and Vishal.

## Step 10: Token introspection

**Goal:** close the gap from Step 03. A revoked JWT is still accepted locally until it expires. **Introspection** asks Okta
`POST {issuer}/v1/introspect` on every request, and Okta answers `{"active": false}` as soon as a token is revoked.

```bash
export INTROSPECT_CLIENT_ID={clientIdOfAnAppOnThisAuthServer}      # e.g. the lab web client
export INTROSPECT_CLIENT_SECRET={fromYourSecretStoreOrDotEnv}     # never commit it
```

**Two filter chains**, and the first one whose `securityMatcher` matches handles the request:

| Order | Chain | Matches | Token check |
|---|---|---|---|
| `@Order(1)` | `IntrospectionConfig.introspectionOnly` | `/introspect/**` | `opaqueToken(...)`: one call to Okta per request |
| `@Order(2)` | `SecurityConfig.api` | everything else | local JWT (JWKS signature, `iss`, `aud`, `exp`) |

The introspector (`IntrospectionConfig`):

- `SpringOpaqueTokenIntrospector` calls Okta with the client ID and secret (HTTP Basic) and maps `scope` to `SCOPE_*`.
- `withOktaRules(...)` adds two things. The token must be **for this API** (`aud` contains `api://orders`), because
  `active` alone only says Okta issued it. And the same `PERM_*`/`ROLE_*` mapping as the JWT path applies.
- With no `INTROSPECT_CLIENT_ID` set, `/introspect/**` answers `401 "introspection not configured"`, and the JWT endpoints still work.

**A bug worth learning from**, in `IntrospectionController.str(Object)`:

```java
"caller", String.valueOf(p.getAttribute("sub"))   // compiles, then ClassCastException: String cannot be cast to [C
"caller", str(p.getAttribute("sub"))              // static String str(Object v) { return String.valueOf(v); }
```

`getAttribute` is generic (`<A> A getAttribute(String)`), so javac picks the **most specific** overload,
`String.valueOf(char[])`, and inserts a cast to `char[]`. Okta returns `sub` as a String, `active` as a Boolean and
`permissions` as a List, so every call failed with a `500`. A helper that takes `Object` pins the call to `valueOf(Object)`.
The same fix is in `../day05-resource-server`.

| | Local JWT (`/api/**`) | Introspection (`/introspect/**`) |
|---|---|---|
| Cost | none per request (keys cached) | one HTTP call to Okta per request |
| Revoked token | accepted until `exp` | rejected immediately |
| Needs a secret | no | yes, the client credentials |
| Works for opaque tokens | no | yes |

**Try it:** get a token, call `/introspect/orders` (`200`), revoke the token (`POST /v1/revoke`, or sign out in the SPA
with revoke on), and call it again (`401`). `/api/orders` with the same token keeps answering `200` until the token expires.

**Test:** `IntrospectionTest` uses `opaqueToken()`. It covers the String/Boolean/List regression, `403` without the scope,
`401` when introspection isn't configured, and a unit test of the audience check and authority mapping.

## Step 11: Tests, the authorization matrix

**Goal:** prove who can do what, and catch it when a change quietly opens or closes a door.

`AuthorizationMatrixTest` turns the whole API into one table. Each row is method, path, user and expected status, and
JUnit prints it as a sentence (`GET /api/authz/role as elisha -> 403`). A second table checks that every protected endpoint
returns `401` without a token.

```java
Arguments.of("DELETE", "/api/orders/A-404", "elisha", 403),   // has the scope, not the permission
Arguments.of("DELETE", "/api/orders/A-404", "abhi",   404),   // allowed; the order just doesn't exist
Arguments.of("GET",    "/api/authz/orders/A-3001", "abhiMobile", 200),  // owner, even without PERM_admin
```

How the tests avoid Okta:

| Tool | What it does |
|---|---|
| `@MockitoBean JwtDecoder` | replaces the Okta decoder, so there are no JWKS or discovery calls (the issuer is set to an unreachable address on purpose) |
| `jwt().jwt(j -> …claim("scp", …).claim("permissions", …).claim("groups", …))` | puts a ready-made token in the security context |
| `.authorities(t -> OktaAuthorities.jwtConverter().convert(t).getAuthorities())` | uses the **production** claim mapping, not the test default (`SCOPE_read`) |
| `opaqueToken().attributes(…).authorities(…)` | the same idea for the introspection chain (Step 10) |
| `DemoUsers` | the Day 5 users: Elisha (Customers), Parth (Sales), Abhi and Shwetha (FC Admins), Vishal (none), Abhi on mobile |

| Test class | Tests | Covers |
|---|---|---|
| `AuthorizationMatrixTest` | 61 | every endpoint × user, plus `401` without a token |
| `AuthzVariantsTest` | 8 | each `@PreAuthorize`/`@Secured`/`@RolesAllowed`/meta-annotation style |
| `OwnershipTest` | 3 | `@orderGuard`, `@PostAuthorize`, `@PostFilter` |
| `OrdersApiTest` | 6 | `/api/orders` scope + permission rules |
| `CorsAndWhoAmITest` | 4 | preflight, rejected origin, CORS headers, `/whoami` |
| `IntrospectionTest` | 4 | opaque principal (String/Boolean/List regression), audience check |
| `OktaAuthoritiesTest` | 3 | claim to authority mapping, as a plain unit test |

**Run:** `mvn verify`. The expected result is 89 tests, 0 failures, in a few seconds.

**Exercise:** change `@PreAuthorize("hasAuthority('PERM_orders:read')")` on `OrdersController.list()` to `isAuthenticated()`
and run the tests. The `GET /api/orders as vishal -> 403` row turns red. That's the point of the matrix.

### Where this ends up compared with `../day05-resource-server`

Same package, port, properties, claim mapping, `/api/authz/**` showcase, ownership demo, CORS and introspection. The
reference also has extras that are left out here to keep each step small:

- JSON error bodies naming the missing authority (here: the standard `WWW-Authenticate` header only);
- `/api/orders/verified`, plus introspection on top of JWT for sensitive calls ("Example 2");
- CSRF is disabled here because the API is stateless and uses bearer tokens only. The reference keeps Spring's default,
  which already skips CSRF for bearer requests.

## Okta settings these steps expect

These are the Day 5 lab settings. Use placeholders for your own org; never commit real values.

| Thing | Value |
|---|---|
| Authorization server | Custom AS, issuer `https://{yourOktaDomain}/oauth2/{ordersAuthServerId}` |
| Audience | `api://orders` |
| Scopes | `orders:read`, `orders:create`, `orders:delete` |
| `groups` claim (access token) | Groups filter, for example "Matches regex" `.*` |
| `permissions` claim (access token) | Expression `Arrays.flatten(user.getGroups({"group.profile.name": {"Sales", "Customers", "FC Admins"}, "operator": "EXACT"}).![profile.permissions])`, built from a `permissions` string-array attribute on each group. See [`../OIDC-custom-claims-examples.md`](../OIDC-custom-claims-examples.md) |
| Groups to permissions | Customers: `orders:read`. Sales: `orders:read`, `orders:create`. FC Admins: `orders:read`, `orders:create`, `orders:delete`, `admin` |
| Demo users | Elisha (Customers), Parth (Sales), Abhi and Shwetha (FC Admins), Vishal (no orders group) |
