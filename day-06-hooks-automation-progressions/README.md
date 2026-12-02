# Day 6: hooks and API automation, step by step

This folder continues the Day 5 **orders API** ([`../day-05-resource-server-progressions`](../day-05-resource-server-progressions),
Steps 01 to 11) with the Day 6 topics: **event hooks, token inline hooks, the System Log API and bulk provisioning**.
Each step is one small commit, numbered on from Day 5, so the same app keeps growing.

It covers the Java side of Labs 6.1 to 6.4. The Node.js samples the guide uses
([`../day06-event-hook`](../day06-event-hook), [`../day06-token-hook`](../day06-token-hook),
[`../day06-system-log`](../day06-system-log), [`../day06-bulk-provisioning`](../day06-bulk-provisioning)) do the same
jobs; the hook paths (`/okta/events`, `/okta/token`), the `HOOK_SECRET` value and the `customerTier` claim are the same, so
either one can sit behind the hook Okta calls.

**Stack:** Spring Boot 4.1.3, Spring Security 7.1.x, Java 17+, Maven 3.9+. No new dependencies.

> This README grows with the code. At this commit it covers **Steps 12 to 17**.

## How to follow along

Every step is one commit on the `progressions` branch, and each commit message starts with `Step NN:`.
One branch holds every day: Day 5 (`day-05-resource-server-progressions`, Steps 01-11) comes first, then Day 6.

```bash
git clone https://github.com/EEWorx-Dev/okta-lab-examples.git
cd okta-lab-examples
git checkout progressions
git log --oneline --reverse -- day-06-hooks-automation-progressions   # one line per step

# Jump to a step (detached HEAD) by its message, no SHA needed:
git checkout $(git log progressions --format=%h --grep='^Step 13:')
cd day-06-hooks-automation-progressions && mvn verify

git show <sha> -- day-06-hooks-automation-progressions        # what one step changed
git checkout progressions                               # back to the latest step
```

**Run any step:** `mvn spring-boot:run` (or `mvn package && java -jar target/*.jar`) from this folder. Port `8081`, like Day 5.
**Test any step:** `mvn verify`. Every step compiles and its tests pass, and none of the tests call Okta.

## Where this starts: Day 5, Steps 01 to 11

The first three commits on this folder (`Day 6 baseline 1/3` to `3/3`) copy the Day 5 final state unchanged (only the
Maven `artifactId`, the application class comment and this README differ).
What you already have, from Day 5:

| Step | Day 5 topic |
|---|---|
| 01-02 | plain REST API, then Spring Security and your own `SecurityFilterChain` |
| 03-04 | Okta resource server (signature, `iss`, `aud`, `exp`) and `SCOPE_*` URL rules |
| 05-08 | `OktaAuthorities` (`PERM_*`, `ROLE_*`), `@PreAuthorize`, meta-annotations, ownership with `@orderGuard` |
| 09-11 | CORS for the SPA and `/whoami`, token introspection, the authorization matrix tests |

The Day 5 README explains each of them: [`../day-05-resource-server-progressions/README.md`](../day-05-resource-server-progressions/README.md).

## Day 6 steps at a glance

| Step | What you learn | Files touched | Try it | Expected |
|---|---|---|---|---|
| [12](#step-12-event-hook-endpoint-and-the-verification-challenge) | An `@Order(0)` chain for `/okta/**` and Okta's one-time `X-Okta-Verification-Challenge` | `hooks/HooksSecurityConfig`, `hooks/EventHookController` (new), sample payload, `EventHookVerificationTest` | `curl -H 'X-Okta-Verification-Challenge: hello123' localhost:8081/okta/events` | `{"verification":"hello123"}` |
| [13](#step-13-hook-secret-event-parsing-and-replay-protection) | Constant-time shared-secret check, Okta's event payload, de-duplication by event `uuid` | `hooks/HookSecret`, `HookSecretFilter`, `EventHookPayload`, `EventProcessor`, `HookEventsController` (new), `HooksSecurityConfig`, `application.properties`, 2 new tests | send the sample delivery twice with `Authorization: $HOOK_SECRET` | `200` twice; log says `processed=1`, then `duplicates=2`; no secret: `401` |
| [13b](#step-13b-event-hook-does-real-work-offboarding-and-onboarding) | The event hook does real work: deactivate/suspend blocks the user at the API even with a valid token, activate unblocks, create provisions a default tier record | `hooks/BlockedUsers`, `BlockedUserFilter`, `CustomerTierDirectory` (new), `EventProcessor`, `SecurityConfig`, `Order`, `OrdersController`, `HookEventsController`, 3 sample payloads, `OffboardingOnboardingTest` | send `event-hook-deactivate.json`, then call `/api/orders` with that user's token | `403 user_blocked`; after `event-hook-activate.json`: `200` |
| [14](#step-14-token-inline-hook-adds-customertier) | A token inline hook: Okta asks your service while minting tokens; JSON Patch commands | `hooks/TokenHookController`, `hooks/CustomerTierDirectory` (new), `customer-tiers.csv`, `application.properties`, sample request, `TokenHookTest` | `curl -X POST -H "Authorization: $HOOK_SECRET" -d @src/test/resources/okta/token-hook-request.json localhost:8081/okta/token` | `com.okta.access.patch` + `com.okta.identity.patch` adding `customerTier: gold` |
| [15](#step-15-the-orders-api-enforces-customertier-with-preauthorize) | Use a hook-added claim in `@PreAuthorize`: `customerTier` to `TIER_*`, failing closed | `OktaAuthorities`, `IntrospectionConfig`, `OrdersController`, `WhoAmIController`, `DemoUsers`, `CustomerTierTest` (new) | `curl -X POST -H "Authorization: Bearer $TOKEN" -d '{"item":"YubiKey","total":55}' localhost:8081/api/orders/express` | Parth (gold) `201`; Abhi (standard) `403`; no claim `403` |
| [16](#step-16-system-log-reader-with-a-filter-and-pagination) | `GET /api/v1/logs`: SCIM filter, bounded query, `Link rel="next"` pagination, Okta errors | `ops/SystemLogClient`, `OktaApi`, `OktaApiException`, `SystemLogCommand` (new), `OrdersApiApplication`, security configs, `FakeOkta` + 2 tests | `java -jar target/*.jar --app.mode=syslog --filter='eventType sw "user.lifecycle"' --hours=24` | one line per event, then `N of M event(s) shown ..., P page(s)` |
| [17](#step-17-bulk-provisioning-idempotent-rate-limit-safe-auditable) | Idempotent CSV provisioning, `X-Rate-Limit-*` handling with backoff and jitter, a JSONL audit trail, dry run by default | `ops/RateLimitedOkta`, `BulkProvisioner`, `AuditLog`, `BulkProvisionCommand` (new), `sample-data/new-hires.csv`, `BulkProvisionerTest` | `java -jar target/*.jar --app.mode=provision --apply --okta-domain=http://localhost:9000 --group-id=00gSALES`, twice | 1st: `created=5` with `429` retries; 2nd: `existing=5 created=0` |

This branch also pretty-prints every hook request and response at INFO (`=== HOOK REQUEST ===` / `=== HOOK RESPONSE ===`), with the Authentication header masked. Turn it off with `HOOK_LOG_PAYLOADS=false`. Covered by `HookPayloadLoggingTest`.

A standalone Node.js token inline hook, with the same secret, the same `customerTier` claim and the same request/response logging, lives in [`node-token-hook/`](node-token-hook/). Point Okta at `https://node-hooks.okta-lab.eeworx.dev/okta/token` to try it without touching the Java app.

## Step 12: Event hook endpoint and the verification challenge

**Goal:** give Okta a URL it can deliver events to (Lab 6.2), and pass the **one-time verification**.

**What changed**

- `hooks/HooksSecurityConfig` (new): a third filter chain, `@Order(0)`, only for `/okta/**`. Okta doesn't send an
  OAuth token to a hook, so the JWT chain from Day 5 must not handle these URLs (it would answer `401` to every Okta call).
  At this step the chain is **open** (`permitAll`). Step 13 closes it.
- `hooks/EventHookController` (new):
  - `GET /okta/events` reads `X-Okta-Verification-Challenge` and answers `200 {"verification": "<same value>"}` as JSON.
    No header gives `400`.
  - `POST /okta/events` acknowledges with `200` and logs how many events arrived.
- `src/test/resources/okta/event-hook-user-lifecycle.json` (new): a sample delivery in Okta's format, with one
  `user.lifecycle.create` and one `user.lifecycle.deactivate` event.
- `EventHookVerificationTest` (new, 5 tests).

| Order | Chain | Matches | Check |
|---|---|---|---|
| `@Order(0)` | `HooksSecurityConfig.hooks` | `/okta/**` | none yet (Step 13: shared secret) |
| `@Order(1)` | `IntrospectionConfig.introspectionOnly` | `/introspect/**` | Okta introspection (Step 10) |
| `@Order(2)` | `SecurityConfig.api` | everything else | local JWT (Step 03) |

**Why the challenge exists:** it proves to Okta that whoever runs the URL agreed to receive events, so nobody can point a
hook at someone else's server. It does **not** authenticate Okta to you: anyone can send a `GET` with that header. That's
the job of the secret in Step 13 (see the handout `handouts/pkce-event-hooks` on `main`).

**How to run**

```bash
mvn spring-boot:run          # port 8081
```

**Curl to try**

```bash
curl -s -H 'X-Okta-Verification-Challenge: hello123' localhost:8081/okta/events      # {"verification":"hello123"}
curl -s -o /dev/null -w '%{http_code}\n' localhost:8081/okta/events                    # 400
curl -s -o /dev/null -w '%{http_code}\n' -X POST -H 'Content-Type: application/json' \
  -d @src/test/resources/okta/event-hook-user-lifecycle.json localhost:8081/okta/events   # 200
curl -s -o /dev/null -w '%{http_code}\n' localhost:8081/api/orders                     # still 401
```

**In Okta:** the hook URL is `https://{publicHost}/okta/events`. Clicking **Verify** sends the `GET` above. Don't
register an open endpoint in a real org; continue to Step 13 first.

## Step 13: Hook secret, event parsing and replay protection

**Goal:** accept hook calls only from Okta, read the events properly, and survive **at-least-once** delivery.

**What changed**

- `hooks/HookSecret` (new): compares the header Okta sends with `HOOK_SECRET` in **constant time**. Both values are
  hashed to SHA-256 and compared with `MessageDigest.isEqual`, so neither the matching prefix nor the length leaks
  through response times. No secret configured means nothing matches (**fail closed**).
- `hooks/HookSecretFilter` (new): runs in the `/okta/**` chain only and answers `401` before any controller runs. It isn't
  a `@Component`, because Spring Boot would register a `Filter` bean for every URL. It never logs the secret.
- `hooks/EventHookPayload` (new): records for Okta's delivery format. Unknown fields are ignored, so new Okta fields don't break it.
- `hooks/EventProcessor` (new): remembers each event's `uuid` (its System Log eventId) and **skips a second copy**,
  so a retry or a replay is acknowledged but not processed twice. `LAB_PREFIX` skips other participants' events in the shared org.
- `hooks/HookEventsController` (new): `GET /api/hooks/events` lists what arrived, newest first. It's under `/api/**`,
  so it's the Day 5 JWT chain plus `@PreAuthorize("hasAuthority('PERM_admin')")`: FC Admins only.
- `application.properties`: `app.hooks.secret=${HOOK_SECRET:}`, `app.hooks.header` (default `Authorization`), `app.hooks.lab-prefix=${LAB_PREFIX:}`.
- Tests: `HookSecretTest` (new, 5), `EventHookProcessingTest` (new, 4); `EventHookVerificationTest` now sends the secret.

```
Okta  --GET or POST /okta/events, Authorization: <HOOK_SECRET>-->  HookSecretFilter  --no match--> 401
                                                                         | match
                                                         EventHookController -> EventProcessor
                                                                                  seen uuid?  yes -> "duplicate", 200
                                                                                  other prefix?    -> "skipped",   200
                                                                                  else             -> "processed", 200
```

| Id in the payload | Identifies | Use it for |
|---|---|---|
| top-level `eventId` | one **delivery** (one POST) | logging and support tickets |
| `data.events[].uuid` | one **event** (the System Log eventId) | the de-duplication key |

**How to run**

```bash
export HOOK_SECRET="Basic $(openssl rand -hex 24)"   # the same value goes into Okta; don't echo it in class chat
export LAB_PREFIX=jd                                 # shared org: only jd-* users
mvn spring-boot:run
```

**Curl to try** (or the guide's `tools/simulate-okta-hooks.sh events` with `HOOK_URL=http://localhost:8081/okta/events`)

```bash
curl -s -o /dev/null -w '%{http_code}\n' -H 'X-Okta-Verification-Challenge: hi' localhost:8081/okta/events   # 401
curl -s -H "Authorization: $HOOK_SECRET" -H 'X-Okta-Verification-Challenge: hi' localhost:8081/okta/events # {"verification":"hi"}
for i in 1 2; do curl -s -o /dev/null -w '%{http_code}\n' -X POST -H "Authorization: $HOOK_SECRET" \
  -H 'Content-Type: application/json' -d @src/test/resources/okta/event-hook-user-lifecycle.json localhost:8081/okta/events; done
# the log shows: processed=1 skipped=1, then duplicates=2
curl -s -H "Authorization: Bearer $ABHI_TOKEN" localhost:8081/api/hooks/events     # FC Admins only
```

**Exercise:** remove the `seen.add(...)` check and send the delivery twice. Then think about what "process" would mean
for a real side effect, such as creating an account downstream or sending a welcome email.

## Step 13b: event hook does real work (offboarding and onboarding)

**Goal:** until now the event hook only *recorded* events. Now it acts on three of them, which is what an event hook is for.

**The gap this closes.** An access token is a signed JWT. The API checks it locally (signature, `exp`) and never asks
Okta again, so when you **deactivate or suspend** a user in Okta, their token keeps working **until it expires**.
You can't recall a JWT. What you can do is keep your own list and let Okta's event hook update it the moment the
admin clicks Deactivate. That is the whole idea: *the token says who they were; the event says whether they still may.*

| Okta event (`eventType`) | What the app does | `Handled.outcome` shown by `GET /api/hooks/events` |
|---|---|---|
| `user.lifecycle.deactivate`, `user.lifecycle.suspend` | add the user to `BlockedUsers` (by login **and** Okta id) | `blocked` (or `already-blocked`) |
| `user.lifecycle.activate`, `reactivate`, `unsuspend` | remove the user from `BlockedUsers` | `unblocked` (or `was-not-blocked`) |
| `user.lifecycle.create` | write a default tier (`silver`, `NEW_USER_TIER`) into `CustomerTierDirectory` unless the user already has one | `provisioned` (or `already-provisioned`) |
| anything else | just recorded | `processed` |

An event whose `outcome.result` is not `SUCCESS` changes nothing (`ignored (FAILURE)`). Duplicate-skip and the `LAB_PREFIX`
filter from Step 13 still run first, so a replayed deactivate is not applied twice and other participants' users are untouched.

**What changed**

- `hooks/BlockedUsers` (new): the blocked list, in memory (a restart forgets it; a real service uses its database or a shared cache).
- `hooks/BlockedUserFilter` (new): after the bearer token is validated, any `/api/orders/**` call (including `POST /api/orders/express`
  from Step 15) by a blocked user gets **`403 {"error":"user_blocked"}`**. 403, not 401: the token is fine, the user is no longer allowed.
  It matches the token's `sub` (the Okta login), and the `preferred_username` / `uid` / `login` claims if present.
- `Order` has a new `locked` flag; `GET /api/orders` sets it to `true` for orders created by a blocked user, so the UI can grey them out.
- `hooks/CustomerTierDirectory` (new): the "external system" of tier records. Step 14 loads a seed CSV into it and the token hook reads it,
  so a user provisioned here gets their tier in the very first token.
- `hooks/EventProcessor`: the `act(...)` method that does the table above. `GET /api/hooks/blocked` (FC Admins) lists who is blocked.
- Tests: `OffboardingOnboardingTest` (new, 13): deactivate/suspend block, unblock, locked orders, Okta failure ignored, replay skipped,
  block by Okta id, provisioning never overwrites a tier, admin-only list, and the three sample payloads below.

**How to run** (same as Step 13)

```bash
export HOOK_SECRET="Basic $(openssl rand -hex 24)"; export LAB_PREFIX=jd   # LAB_PREFIX empty = handle every user
mvn spring-boot:run
```

**Curl demo** with the sample payloads (the sample user is `jd-leaver@example.com`)

```bash
H="Authorization: $HOOK_SECRET"; J='Content-Type: application/json'; P=src/test/resources/okta
curl -s -H "Authorization: Bearer $LEAVER_TOKEN" -o /dev/null -w '%{http_code}\n' localhost:8081/api/orders       # 200: still employed
curl -s -H "$H" -H "$J" -d @$P/event-hook-deactivate.json -o /dev/null -w '%{http_code}\n' localhost:8081/okta/events   # 200
curl -s -H "Authorization: Bearer $LEAVER_TOKEN" localhost:8081/api/orders                                       # 403 {"error":"user_blocked",...}  same token!
curl -s -H "Authorization: Bearer $ABHI_TOKEN" localhost:8081/api/hooks/events | head -c 300                     # outcome "blocked"
curl -s -H "Authorization: Bearer $ABHI_TOKEN" localhost:8081/api/hooks/blocked                                  # [{"login":"jd-leaver@example.com",...}]
curl -s -H "$H" -H "$J" -d @$P/event-hook-activate.json -o /dev/null -w '%{http_code}\n' localhost:8081/okta/events   # 200: back in
curl -s -H "Authorization: Bearer $LEAVER_TOKEN" -o /dev/null -w '%{http_code}\n' localhost:8081/api/orders       # 200 again
curl -s -H "$H" -H "$J" -d @$P/event-hook-create.json localhost:8081/okta/events                                 # outcome "provisioned"
```

(`$LEAVER_TOKEN` is any valid access token for `jd-leaver@example.com`; without a real one, `mvn test -Dtest=OffboardingOnboardingTest` runs the same story.)

**Good to know:** this protects *this* API only. Other systems that accepted the token keep honouring it until it expires, so also keep
access tokens short and revoke the refresh token (Day 5). Event hooks are at-least-once and not ordered: a late `activate` can arrive
after a newer `deactivate`, so a production service compares the event `published` time before it flips the state.

**Exercise:** deactivate the user in your Okta org while the SPA is signed in. How long until the API refuses them? (Instantly, once the hook delivers.) Then
turn the hook off and try again: the old token keeps working until `exp`.

## Step 14: Token inline hook adds `customerTier`

**Goal:** put data from **outside Okta** into the tokens Okta mints (Lab 6.3), here a customer tier from a CRM-like source.

**What changed**

- `hooks/TokenHookController` (new): `POST /okta/token`. Okta calls it while minting tokens, **waits for the answer**
  (about 3 seconds at most) and applies the returned commands, which are JSON Patch operations:
  `com.okta.access.patch` for the access token, plus `com.okta.identity.patch` only when an ID token is minted (`openid`).
- `hooks/CustomerTierDirectory` (extended; it started in Step 13b): the "external system", now seeded from a `login,tier` CSV at
  startup. Lookups ignore case; unknown users get `standard`. Users the event hook provisioned (Step 13b `user.lifecycle.create`)
  are in the same store, so their **first** token already says `silver` instead of `standard`.
- `src/main/resources/customer-tiers.csv` (new): Parth `gold`, Elisha `gold`, Abhi `standard`, Shwetha `platinum`.
  Override it with `TIERS_FILE=file:./my-tiers.csv`.
- `application.properties`: `app.hooks.tiers-file`, `app.hooks.default-tier`.
- The same `HookSecretFilter` protects `/okta/token`: one `/okta/**` chain, one `HOOK_SECRET`.
- `src/test/resources/okta/token-hook-request.json` (new): a sample `com.okta.oauth2.tokens.transform` request for Parth.
- `TokenHookTest` (new, 5 tests).

```json
{"commands":[
  {"type":"com.okta.access.patch",   "value":[{"op":"add","path":"/claims/customerTier","value":"gold"}]},
  {"type":"com.okta.identity.patch", "value":[{"op":"add","path":"/claims/customerTier","value":"gold"}]}]}
```

| Event hook (Steps 12-13) | Token inline hook (this step) |
|---|---|
| after the fact, asynchronous | during sign-in, synchronous: the user is waiting |
| Okta ignores your answer (just `200`) | your answer **changes the token** |
| retried once on failure | on failure or timeout the token is issued **without** your claim |
| verification `GET` once | no verification step |

The claim is `customerTier`, the same as the Node sample in `../day06-token-hook` and the guide, so either service can sit
behind the hook. Use `"op": "replace"` if the claim already exists on the authorization server; `add` fails then.

**How to run**

```bash
export HOOK_SECRET="Basic $(openssl rand -hex 24)"
mvn spring-boot:run
```

**Curl to try** (or `tools/simulate-okta-hooks.sh token` with `HOOK_URL=http://localhost:8081/okta/token`)

```bash
curl -s -X POST -H "Authorization: $HOOK_SECRET" -H 'Content-Type: application/json' \
  -d @src/test/resources/okta/token-hook-request.json -w '  [%{http_code} in %{time_total}s]\n' localhost:8081/okta/token
# {"commands":[... "value":"gold" ...]}  [200 in 0.07s]
```

**In Okta (trainer, Super Admin):** Workflow > Inline Hooks > Add Inline Hook > Token, URL `https://{publicHost}/okta/token`,
authentication field `authorization`, secret = `HOOK_SECRET`. Then on the orders authorization server, edit the access policy
rule and choose the hook under **Use this inline hook**. New tokens then carry `customerTier`.

## Step 15: The orders API enforces `customerTier` with `@PreAuthorize`

**Goal:** close the loop with Day 5. The claim the hook adds (Step 14) now **decides access** in the API.

**What changed**

- `OktaAuthorities.tier(...)` (new): `customerTier: "gold"` becomes the authority `TIER_gold`, next to `SCOPE_*`, `PERM_*`
  and `ROLE_*`. Only simple names map, and a missing claim maps to nothing.
- `IntrospectionConfig`: the same mapping for opaque tokens on `/introspect/**`.
- `OrdersController`: `POST /api/orders/express`, for gold and platinum customers who may create orders:

```java
@PostMapping("/api/orders/express")
@PreAuthorize("hasAuthority('PERM_orders:create') and hasAnyAuthority('TIER_gold', 'TIER_platinum')")
// or, reading the claim directly:
// @PreAuthorize("hasAuthority('PERM_orders:create') and {'gold','platinum'}.contains(principal.claims['customerTier'])")
```

- `WhoAmIController`: shows `tier` and the `customerTier` claim.
- `DemoUsers.token(..., tier)`: the test tokens can carry the claim.
- `CustomerTierTest` (new, 8 tests).

| Caller | Scope `orders:create` | `PERM_orders:create` | `customerTier` | `POST /api/orders/express` |
|---|---|---|---|---|
| Parth (Sales) | yes | yes | `gold` | **201** |
| Shwetha (FC Admins) | yes | yes | `platinum` | **201** |
| Abhi (FC Admins) | yes | yes | `standard` | 403 |
| Elisha (Customers) | yes | no | `gold` | 403 |
| Parth, token minted while the hook was down | yes | yes | (missing) | 403 |
| Parth via a client without `orders:create` | no | yes | `gold` | 403 (URL rule, `insufficient_scope`) |

Three independent sources now meet in one decision: the **client's scopes** (authorization server policy), the **user's
permissions** (Okta groups) and the **customer tier** (an external system, through the hook). A missing tier claim
**fails closed**, which matters because Okta issues tokens without the claim when the hook fails.

**How to run**

```bash
export ORDERS_ISSUER=https://{yourOktaDomain}/oauth2/{ordersAuthServerId} ORDERS_AUDIENCE=api://orders
mvn spring-boot:run
```

**Curl to try** (a token minted after the trainer attached the Step 14 hook to the access policy rule)

```bash
curl -s -H "Authorization: Bearer $TOKEN" localhost:8081/whoami | jq '.tier, .claims.customerTier'
curl -i -X POST -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"item":"YubiKey 5C","total":55}' localhost:8081/api/orders/express      # Parth 201, Abhi 403
```

**Exercise:** stop the hook service, get a new token for Parth (sign-in still works), and call `/api/orders/express`
again. Then find the failure in the System Log with Step 16: `eventType sw "inline_hook"`.

**Step 13b meets Step 15:** `POST /api/orders/express` is under `/api/orders/**`, so `BlockedUserFilter` also stops a deactivated gold customer
there, before `@PreAuthorize` runs: a valid `customerTier` claim does not outlive the account (`aBlockedGoldCustomerLosesTheExpressEndpointToo`).

## Step 16: System Log reader with a filter and pagination

**Goal:** query Okta's audit trail from code (Lab 6.1): a bounded query with a SCIM filter, following every page.

**What changed**

- `ops/SystemLogClient` (new): `GET /api/v1/logs` with `since`, `until`, `filter`, `q`, `limit` and
  `sortOrder=ASCENDING`, using Spring's `RestClient`. It follows the `Link: <...>; rel="next"` header **exactly as given**
  (the `after` cursor is opaque) until the last page, with a `--max-pages` safety stop for the busy shared org.
- `ops/OktaApi` (new): domain, token and scheme (`Bearer` for a service-app access token from Day 4, `SSWS` for an API
  token). Its `toString()` hides the token, so it can't leak into a log line.
- `ops/OktaApiException` (new): Okta's `errorCode`, `errorSummary`, `errorCauses` and `errorId`.
- `ops/SystemLogCommand` (new): runs when you start the jar with `--app.mode=syslog`, prints one line per event and a summary.
  `--prefix` (or `LAB_PREFIX`) keeps only events whose actor or target starts with `{px}-`.
- `OrdersApiApplication`: with `--app.mode=...` the jar starts **without a web server**, runs the command and exits.
  The three security configs are now `@ConditionalOnWebApplication`.
- `application.properties`: `app.okta.domain=${OKTA_DOMAIN:}`, `app.okta.token=${OKTA_TOKEN:}`, `app.okta.auth-scheme=${OKTA_AUTH_SCHEME:Bearer}`.
- Tests: `FakeOkta` (a JDK `HttpServer` standing in for Okta), `SystemLogClientTest` (8), `SystemLogCommandTest` (1).

Why a plain REST client and not the Okta Java management SDK? There's no extra dependency, and you see the HTTP that the
SDK hides: the `Link` header, the `X-Rate-Limit-*` headers (Step 17) and Okta's error body. Porting it to the SDK is the
Lab 6.4 stretch.

**How to run**

```bash
mvn package -DskipTests
export OKTA_DOMAIN=https://{yourOktaDomain} OKTA_TOKEN=...    # okta.logs.read; API token: also OKTA_AUTH_SCHEME=SSWS
java -jar target/okta-orders-api-day06-0.0.1-SNAPSHOT.jar --app.mode=syslog \
  --filter='eventType sw "user.lifecycle"' --hours=24 --prefix=$PX
```

**Try these filters** (Lab 6.1, step 3)

```bash
--filter='eventType eq "user.lifecycle.create"'
--filter='outcome.result eq "FAILURE"' --hours=48
--filter='eventType sw "inline_hook"'           # Step 15 exercise: the token hook failures
--q=$PX-sam.sales@example.com                   # keyword search
--filter='eventType eq user'                    # malformed: HTTP 400 E0000031 ... (errorId ...)
```

Expected output ends with a summary line such as
`12 of 60 event(s) shown for eventType sw "user.lifecycle" since ..., 3 page(s) (prefix jd-)`.

**Stretch:** a **polling** query (no `until`) always returns a `next` link. Store it in a file and resume from it after a
restart. Why is that more reliable than storing the last `published` time?

## Step 17: Bulk provisioning: idempotent, rate-limit safe, auditable

**Goal:** the deck's Day 6 lab (Lab 6.4). Provision a CSV of new hires into Okta and the `{px}-Sales` group so that a
re-run creates no duplicates, a `429` is handled, and every decision is on record.

**What changed**

- `ops/RateLimitedOkta` (new): every management API call goes through it.
  - **429**: wait until `X-Rate-Limit-Reset` (UTC epoch seconds) plus 0-499 ms jitter, then retry.
  - **5xx**: exponential backoff (500 ms, 1 s, 2 s, 4 s) plus jitter.
  - **Before the wall**: when `X-Rate-Limit-Remaining` drops to 2, pause until the window resets.
  - Gives up after 5 attempts. The clock and the sleeper are injected, so the tests check every wait without sleeping.
- `ops/BulkProvisioner` (new): per row `GET /api/v1/users/{login}`, then `200` means **exists** (never overwritten) and
  `404` means **create** (`POST /api/v1/users?activate=false`, so the user is STAGED and gets no email). Then
  `PUT /api/v1/groups/{gid}/users/{id}`, which is idempotent. A bad row is reported with `errorCode` and `errorId`, and the run goes on.
- `ops/AuditLog` (new): append-only JSON Lines (`audit/provision-<run>.jsonl`), one line per decision, flushed at once,
  with `X-Okta-Request-Id`, `X-Rate-Limit-Remaining`, attempts and Okta's `errorId`. It never holds the token.
- `ops/BulkProvisionCommand` (new): `--app.mode=provision`. It's a **dry run by default**: only the lookups run.
  Writes need `--apply`, and `--activate` is refused without `--apply`.
- `sample-data/new-hires.csv` (new): the guide's 5 users at `example.com`. `.gitignore` adds `audit/`.
- `BulkProvisionerTest` (new, 10 tests).

| Property | How |
|---|---|
| Idempotent | the login is the key: look up first, create only on `404`, group add is a `PUT` |
| Rate-limit safe | `X-Rate-Limit-Reset` on `429`, backoff on `5xx`, pause when `Remaining` is low, jitter everywhere |
| Auditable | JSONL per decision with Okta's request id and errorId; a summary line at the end |
| Safe by default | dry run unless `--apply`; STAGED unless `--activate`; `LAB_PREFIX` on login, email and costCenter |

One bug is worth showing the class. `RestClient.uri(String)` treats the string as a **template** and encodes it again,
so `jd-asha.rao%40example.com` went out as `%2540`, Okta answered `404` for a user that exists, and the re-run tried to
create everyone again. Passing a `URI` fixes it, and `theLoginIsEncodedExactlyOnce` guards it.

**How to run**

```bash
mvn package -DskipTests
J=target/okta-orders-api-day06-0.0.1-SNAPSHOT.jar

# 1) rehearse offline against the guide's mock (429 on every 4th call); run it twice
node ../mock-okta/mock-okta.mjs &
OKTA_TOKEN=test java -jar $J --app.mode=provision --apply --okta-domain=http://localhost:9000 --group-id=00gSALES --prefix=$PX
#   1st run: "+ created" x5 and some "HTTP 429 ... retry 1 in 1900 ms"; 2nd run: "= exists" x5, created=0

# 2) dry run against the org: lookups only (okta.users.read is enough)
export OKTA_DOMAIN=https://{yourOktaDomain} OKTA_TOKEN=...      # API token: also OKTA_AUTH_SCHEME=SSWS
java -jar $J --app.mode=provision --prefix=$PX                  # "+ would create ..." and "(dry run: nothing was written)"

# 3) real run, when the trainer says (okta.users.manage + okta.groups.manage)
java -jar $J --app.mode=provision --apply --group-id=$SALES_GROUP_ID --prefix=$PX
jq -c 'select(.action != "exists")' audit/provision-*.jsonl     # what changed, with Okta request ids
```

Then verify with Step 16: `--app.mode=syslog --filter='eventType eq "user.lifecycle.create"' --hours=2 --prefix=$PX`.

**Break it on purpose** (guide step 6): add a row with an invalid email. It fails with
`HTTP 400 E0000001 Api validation failed: email ... (errorId ...)`, and the other rows still go through.

### Day 6 tests at Step 17

| Test class | Tests | Covers |
|---|---|---|
| `EventHookVerificationTest` | 5 | verification challenge, sample delivery (Step 12) |
| `HookSecretTest` | 5 | constant-time compare, wrong or missing secret, fail closed (Step 13) |
| `EventHookProcessingTest` | 4 | prefix filter, replay skipped, admin-only event list (Step 13) |
| `OffboardingOnboardingTest` | 14 | deactivate/suspend blocks, activate unblocks, locked orders, provisioning, express endpoint (Step 13b, +1 in Step 15) |
| `TokenHookTest` / `OnboardingTierTest` | 5 + 1 | access + identity patch, default tier, secret; a provisioned user's first token says `silver` (Step 14) |
| `CustomerTierTest` | 8 | `@PreAuthorize` with `TIER_*`, missing claim fails closed (Step 15) |
| `SystemLogClientTest` / `SystemLogCommandTest` | 8 + 1 | filter, `Link` pagination, errors, no-web command mode (Step 16) |
| `BulkProvisionerTest` | 10 | dry run, re-run, 429/5xx, low-water pause, bad row, audit, encoding (Step 17) |
| `HookPayloadLoggingTest` | 3 | pretty-printed request/response logs, secret header masked, 401s still logged |
| Day 5 classes (unchanged) | 89 | Steps 01-11 |

**Run:** `mvn verify`. The expected result is 155 tests, 0 failures, and no Okta calls.

## Okta settings these steps expect

Use placeholders for your own org; never commit real values (tokens, hook secrets, client secrets).

**From Day 5 (unchanged):**

| Thing | Value |
|---|---|
| Authorization server | Custom AS, issuer `https://{yourOktaDomain}/oauth2/{ordersAuthServerId}` |
| Audience | `api://orders` |
| Scopes | `orders:read`, `orders:create`, `orders:delete` |
| `groups` / `permissions` claims (access token) | as in the Day 5 README |
| Demo users | Elisha (Customers), Parth (Sales), Abhi and Shwetha (FC Admins), Vishal (no orders group) |

**Day 6 additions (each one is set up by the trainer in the shared org; Super Admin only):**

| Thing | Used from | Value |
|---|---|---|
| Event hook | Step 12-13 | URL `https://{publicHost}/okta/events`, authentication field `authorization`, secret = your `HOOK_SECRET`; events `user.lifecycle.create`, `user.lifecycle.deactivate` |
| Token inline hook | Step 14 | URL `https://{publicHost}/okta/token`, authentication field `authorization`, secret = your `HOOK_SECRET` |
| Access policy rule | Step 14-15 | on the orders authorization server: the rule's "Use this inline hook" = the token hook |
| API token or service app | Step 16-17 | `okta.logs.read` (Step 16); `okta.users.manage` + `okta.groups.manage` (Step 17, only with `--apply`) |

`{publicHost}` is wherever this app is reachable over HTTPS: the lab tunnel (`https://{px}-event-hook.okta-lab.eeworx.dev`
pointed at port 8081, or `PORT=8082`), ngrok, or the deployed orders API.
