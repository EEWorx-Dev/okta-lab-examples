# Day 4: Okta Management API examples pack (Postman, Node SDK, Java SDK, curl)

Companion to the Day 4 deck (Module 8A: API architecture and core Management APIs). Lab 4.1 (get a token with a
service app) lives in `../day04-oauth-service-app/`; this folder is everything you do with the token afterwards.

| Path | What | Run |
|---|---|---|
| `okta-day04.postman_collection.json` + `okta-day04.postman_environment.json` | 8 folders, 67 requests, every request has tests | Postman: Import both, pick the environment, set `apiKey` (or use OAuth), run folders. CLI: `npx newman run ...` (see below) |
| `node-sdk/` | `@okta/okta-sdk-nodejs` v7 samples | `cd node-sdk && npm install && node list-users.mjs` |
| `java-sdk/` | `okta-sdk-java` 25.0.6 (Maven) samples | `cd java-sdk && mvn -q compile exec:java -Dmain=lab.ListUsers` |
| `curl/okta-api-cheatsheet.sh` | the same calls in curl + jq, one section per topic | `./curl/okta-api-cheatsheet.sh users-read` |

**Rules for the shared/trial org (read these first)**

1. **Never activate a user.** The org is at its active-user cap. Every sample creates users with `activate=false`
   (status `STAGED`) and deletes them in the same run: `POST .../lifecycle/deactivate` (STAGED -> DEPROVISIONED), then
   `DELETE /api/v1/users/{id}`. The deck's Lab 4.2 steps "activate, suspend, unsuspend" are replaced by this.
2. Everything you create starts with your prefix: `{px}-` (env var `PX`, Postman variable `px`; default `wkshp`).
3. Writes are limited to: STAGED users, a temporary group, and a group rule that stays **INACTIVE**. All are deleted
   by the same folder/script. Apps, authorization servers and policies are **read-only** in this pack.
4. Never put a token, client secret or private key in a file you commit or in chat. Postman: keep `apiKey`,
   `privateKey` and `accessToken` as *secret* variables and only in the **Current value** column (it isn't synced).

Common variables: `OKTA_DOMAIN=https://{yourOktaDomain}` (no `-admin`), `OKTA_API_TOKEN` (SSWS) or the OAuth trio
`OKTA_CLIENT_ID`, `OKTA_KEY_ID`, `OKTA_PRIVATE_KEY_FILE` (+ `OKTA_SCOPES`), and `PX`.

---

## Two ways to authenticate: SSWS vs OAuth for Okta

| | SSWS API token | OAuth 2.0 for Okta (service app) |
|---|---|---|
| Header | `Authorization: SSWS 00a...` | `Authorization: Bearer eyJ...` |
| Who it acts as | the admin who created it, with **all** of that admin's permissions | the service app: **scopes** (what kinds of calls) AND the app's **admin role** (on what) |
| Lifetime | until revoked; expires after 30 days unused | 1 hour; get a new one with client credentials |
| Least privilege | no (all or nothing) | yes: `okta.users.read` cannot write, even with a Super Admin role |
| Where you get it | Security > API > Tokens | `POST {org}/oauth2/v1/token`, `grant_type=client_credentials`, `private_key_jwt` |
| Use for | quick tests, trainer demos, legacy scripts | everything automated (recommended by Okta) |

Only the **org authorization server** (`{org}/oauth2/v1/token`, no server id in the path) issues `okta.*` scopes.
A custom authorization server (`/oauth2/{id}`) cannot issue tokens for the Management API.

Scopes used in this pack:

| Scope | Needed for |
|---|---|
| `okta.users.read` / `okta.users.manage` | list/search/get users / create, update, deactivate, delete |
| `okta.groups.read` / `okta.groups.manage` | list groups, members, rules / create group, membership, rules |
| `okta.apps.read` | apps, app users, app group assignments |
| `okta.schemas.read` | app user schema (3.7) |
| `okta.authorizationServers.read` | authorization servers, scopes, claims, policies, keys |
| `okta.logs.read` | System Log |

Two layers, two different failures: a scope that wasn't granted to the app fails at `/oauth2/v1/token`
(`400 invalid_scope`/`consent_required`, no token at all). A scope that was granted, but the admin role doesn't allow
the call, gets a token and then `403 E0000006` from the API. If the app has no admin role yet, list calls return
`200 []` (an empty list), not a 403.

### Create the service app (trainer or participant; this pack does not create it)

1. Applications > Create App Integration > **API Services** > name `{px}-Lab API Service` > Save.
2. General > Client Credentials > Edit > **Public key / Private key** > Add key > Generate new key. Copy the private
   key as **PEM** into `private-key.pem` (`chmod 600`), note the **KID**, Save. Turn off "Require DPoP" for this lab.
3. **Okta API Scopes** tab: grant the scopes above.
4. **Admin roles** tab: the trainer assigns a role (only a Super Admin can). Least privilege for this pack: a custom
   role with user/group read+manage on your `{px}-` resources, or Read-Only Admin for the read-only folders.
5. **Application rate limits** tab: set the class share the trainer gives you (default 50%).

### The class service app on trial-9871328 (already created, read-only)

| | |
|---|---|
| App | **Day4 Lab API Service (read-only)**, client ID `0oa1aez9ntckGew11698` (API Services, `client_credentials` only, DPoP off) |
| Client auth | `private_key_jwt`, public key kid `NctqY1GxkwYLyEgKRSj35WiMYb-0WI6S` (RS256) |
| Granted scopes | `okta.users.read`, `okta.groups.read`, `okta.logs.read` |
| Admin role | Read-Only Administrator (nothing else) |
| Private key | trainer box only: `day04-okta-api/secrets/private-key.pem` (chmod 600, gitignored; never committed). Share it out of band only if you want participants to use this app; otherwise each participant creates their own app with the steps above |

The Postman environment already has `clientId`, `keyId` and `scopes` for this app; paste the PEM into `privateKey`
(Current value only), run 0.3, then set `authMode=oauth`. What to expect with this app (tested 30 Nov 2026):

- Token: `scp` = the three scopes, `cid` = the client ID, `iss` = `aud` = the org URL, 3600 s lifetime.
- Read calls work: users, groups, System Log (folders 5 and 6, `oauth-for-okta.mjs`, `list-users.mjs`, `system-log-tail.mjs`).
- `GET /api/v1/apps` -> **403** (no `okta.apps.read` scope; 6.5 fails on purpose in OAuth mode). Folders 3 and 4 need
  `okta.apps.read` / `okta.authorizationServers.read`, so run them with SSWS.
- Any write (folders 1 and 2, `create-staged-then-delete.mjs`, `groups.mjs`) -> **403 with an empty body**; the reason is
  in the `WWW-Authenticate` header (`insufficient_scope`), not in an E0000xxx JSON body. Run those with SSWS.
- Asking for a scope that wasn't granted (`OKTA_SCOPES=okta.users.manage`) -> `/token` returns
  `400 consent_required: You are not allowed any of the requested scopes.`

Then use any of:
```bash
# Node (repo script from Lab 4.1)
export OKTA_CLIENT_ID=0oa... OKTA_KEY_ID=... OKTA_PRIVATE_KEY_FILE=./private-key.pem
export OKTA_SCOPES="okta.users.read okta.groups.read okta.logs.read"
export OKTA_TOKEN=$(node ../day04-oauth-service-app/get-token.mjs)
# Node SDK / Java SDK: the same env vars switch the samples to OAuth automatically (authorizationMode PrivateKey)
node node-sdk/oauth-for-okta.mjs
# Postman: fill clientId, keyId, privateKey (PEM), scopes; run "0.3 Get OAuth for Okta token"; set authMode=oauth
```

---

## Postman collection

Folders: **0 Setup and auth** (users/me, org metadata, OAuth for Okta token with a jsrsasign pre-request script that
signs the `private_key_jwt` assertion, Bearer call) · **1 Users** (list, `search=`, `filter=`, `q=`, create STAGED, get by
id and by login, partial update, groups, deactivate, delete, verify 404) · **2 Groups** (create, q/search, add/list/remove
member, rules list/create INACTIVE/delete, clean-up) · **3 Apps** (read-only) · **4 Authorization servers** (read-only) ·
**5 System Log** (bounded, filter, q, polling with the `next` link) · **6 Pagination and rate limits** (Link header, `after`
cursor, a self-looping "follow all pages" request, `X-Rate-Limit-*`) · **7 Error handling** (E0000007, E0000011,
E0000022, E0000001 x2, E0000031, E0000037, E0000003).

How it works:
- The **collection pre-request script** adds `Authorization: SSWS {{apiKey}}` or `Bearer {{accessToken}}` depending on
  `authMode` (`ssws`/`oauth`). Requests that set their own header (7.2, 0.4) and `/oauth2/...`, `/.well-known/...` calls
  are left alone. The collection test script warns when `X-Rate-Limit-Remaining` drops under 20%.
- Tests save ids into **collection variables** (`userId`, `groupId`, `memberId`, `ruleId`, `appId`, `authServerId`,
  `policyId`, `nextUrl`, `logNextUrl`, `accessToken` ...) so each folder runs top to bottom in the Collection Runner.
- `appId` / `authServerId`: folder 3/4 pick your `{px}-` app/server automatically (else a custom OIDC app / custom
  server that isn't the trainer's). To choose one, add `appId` / `authServerId` to the environment (it wins).
- 0.3 downloads jsrsasign 11.1.0 from cdnjs once and caches it in the `jsrsasignLib` collection variable. If your
  network blocks cdnjs, use the manual fallback: `export OKTA_TOKEN=$(node ../day04-oauth-service-app/get-token.mjs)`
  and paste it into `accessToken`, then set `authMode=oauth`.
- 6.4 and 2.6 loop with `pm.execution.setNextRequest`, which only works in the **Collection Runner/newman**. Sent by
  hand, 6.4 fetches one page per click.

CLI run (never put the token on a shared screen):
```bash
npx newman run okta-day04.postman_collection.json -e okta-day04.postman_environment.json \
  --env-var "apiKey=$OKTA_API_TOKEN" --env-var px=$PX \
  --folder "1 Users" --folder "2 Groups" --folder "6 Pagination and rate limits" --folder "7 Error handling"
```
(`--folder` can be repeated. Leave out the OAuth sub-folder unless `clientId`/`keyId`/`privateKey` are set.)

---

## Lab exercises

Timing assumes the class already did Lab 4.1. Each exercise has a Postman folder, an SDK sample and a curl section,
so participants can pick their tool; ask each table to use a different one and compare in the debrief.

### 4.2 Users: search vs filter vs q, and a safe lifecycle (30 min)

Tools: Postman folder **1 Users** · `node node-sdk/search.mjs`, `node node-sdk/create-staged-then-delete.mjs` ·
`java ... -Dmain=lab.CreateStagedUser` · `curl/okta-api-cheatsheet.sh users-read` and `user-lifecycle`.

Steps
1. Run 1.1-1.7. For each, write down which parameter you used and why.
2. Run 1.8 (create STAGED). Look at `_links`: only `activate`, `resetFactors`, `schema`, `self`, `type` are offered. The
   links are the user's *allowed next operations* in that state.
3. Run 1.9 and 1.10: get by id and by login (the `{id}` path segment accepts the login).
4. Run 1.11: partial update with POST. Discuss what a PUT with the same body would do (wipes every other profile field).
5. Run 1.13-1.15: deactivate, delete, verify 404.
6. Immediately re-run 1.2 (`search` for your prefix): the deleted user may still be listed for a few seconds.

Expected output (Node, live run on 26 Nov 2026)
```
created   00u1ac24nffliU5OR698  status=STAGED  login=wkshp-api.learner.mwxydarp@example.com
get       by login -> 00u1ac24nffliU5OR698
update    title=API lab user  (firstName still Api)
deactivate -> DEPROVISIONED
delete    -> gone (a GET now returns 404 E0000007)
```
Done when: the user went STAGED -> DEPROVISIONED -> deleted, and you can explain search vs filter vs q.

| | `search=` | `filter=` | `q=` |
|---|---|---|---|
| Backed by | search index (eventually consistent) | database (consistent) | prefix lookup |
| Attributes | any profile attribute, `status`, `created`, `lastUpdated`, `type.id`... | only `status`, `lastUpdated`, `id`, `profile.login`, `profile.email`, `profile.firstName`, `profile.lastName` | firstName, lastName, email, login |
| Operators | `eq sw co gt ge lt le pr`, `and`, `or`, `sortBy`/`sortOrder` | `eq` (and `gt/ge/lt/le` on `lastUpdated`), `and`/`or` | prefix only |
| Paging | yes (Link) | yes (Link) | first page only, small results |
| Use for | reports, "all users in Sales", sorting | exact lookups, incremental sync on `lastUpdated` | type-ahead |

Using an unsupported attribute/operator in `filter` returns `400 E0000031 Invalid search criteria` (7.6).

### 4.3 Groups, membership, group rules and app assignments (30 min)

Tools: folders **2 Groups** and **3 Apps** · `node node-sdk/groups.mjs` · `-Dmain=lab.Groups` · `cheatsheet groups`, `apps`.

1. Run folder 2 top to bottom in the Runner. 2.5 `PUT` membership returns `204` and is idempotent (run it twice).
2. 2.6 lists members. It **retries**: right after the PUT the list is often empty (seen in our test runs: empty on the
   first 1-2 attempts). That's eventual consistency, not a bug.
3. 2.8 lists the existing group rules (`IsContractor`, `isSales`) and their expressions. 2.9 creates a rule: it is
   **INACTIVE** on creation and the test asserts that. Don't activate it here: activation assigns users org-wide.
4. 2.11-2.14 clean up (rule `DELETE` returns `202 Accepted`, user and group `204`).
5. Folder 3: list apps, read one app's `client_id` and `grant_types`, its group assignments, its users (`scope: GROUP` vs
   `USER`) and its app-user schema.

Expected (Node)
```
group created  00g1ac21whbX6LxEN698  wkshp-api-group-mwxy8dfp  type=OKTA_GROUP
staged user    00u1ac211oeYl0UWg698  wkshp-group.member.mwxy8dfp@example.com  status=STAGED
member added   (PUT, idempotent)
  not listed yet (attempt 1), waiting 1 s: eventual consistency
  member: wkshp-group.member.mwxy8dfp@example.com (STAGED)  [attempt 2]
member removed
user deleted
group deleted
```
Debrief: why GROUP-scoped app assignments are safer than USER ones (leaving the group removes the app).

### 4.4 Pagination and rate limits (25 min)

Tools: folder **6** · `node node-sdk/list-users.mjs` · `-Dmain=lab.ListUsers` · `cheatsheet paging`.

1. 6.1: `limit=2`. Read the two `Link` headers (`rel="self"`, `rel="next"`) and the `X-Rate-Limit-*` headers.
2. 6.2 follows the `next` URL; 6.3 builds the same call from the `after` cursor. Same page. The cursor is opaque: never
   compute it (it isn't an offset).
3. Run folder 6 in the Runner: 6.4 loops over all groups two at a time and stops when there is no `next` link.
4. Convert `X-Rate-Limit-Reset` (UTC epoch seconds): `date -d @<value>` (Linux) / `date -r <value>` (macOS).
5. Compare HTTP calls: `PAGE_SIZE=2 MAX=10 node node-sdk/list-users.mjs` (5 calls) vs `PAGE_SIZE=200` (1 call).

Expected (curl, live)
```
x-rate-limit-limit: 300
x-rate-limit-remaining: 299
x-rate-limit-reset: 1795721959
link: <https://trial-9871328.okta.com/api/v1/users?limit=2>; rel="self"
link: <https://trial-9871328.okta.com/api/v1/users?after=200u19xaa33f4rB9pv698&limit=2>; rel="next"
page 1: Class-Sales, Contractors   ... page 5: sampl2        (no next link -> last page)
```
The Sessions API part of the deck's Lab 4.4 is unchanged (it needs Sam to sign in; not automated here).

### 4.5 Authorization servers through the API: audit a configuration (20 min, read-only)

Tools: folder **4** · `AS_ID=... ./curl/okta-api-cheatsheet.sh authz`.

1. 4.1 lists servers with their audiences. 4.2-4.7 read one server's settings, scopes, claims, access policies, rules
   and signing keys; 4.8 the public discovery document.
2. Exercise: audit the **GK Auth Server** from Day 3 purely through the API and find the problems. Expected findings:
   the audience is the client id (`aud=0oa1abkj6vy382BkB698`) instead of an API identifier like `api://gk-products`;
   a scope is spelled `product:udpate`; and the custom claims (look at `claimType`: `RESOURCE` = access token only,
   `IDENTITY` = ID token).
3. Point participants to their own `{px}-as` by setting `authServerId` in the environment.

### 4.6 System Log: query and poll (20 min)

Tools: folder **5** · `node node-sdk/system-log-tail.mjs` (`FOLLOW=1` to tail) · `-Dmain=lab.SystemLog` · `cheatsheet logs`.

1. 5.1 bounded query (`since` + `until`, `DESCENDING`). 5.2/5.3 `filter` (exact: `eventType eq`, `sw`, `and`).
   5.4 `q` (keywords across fields). Find the events your 4.2/4.3 runs produced.
2. 5.5 starts a **polling** query (`since` only, `ASCENDING`): the response always has a `next` link, even when empty.
   Run 5.6 repeatedly: it returns only new events. This is how a SIEM-style collector works.
3. Notice the lag: events appear a few seconds after the API call that caused them.

Expected (Java, live)
```
2026-11-26T19:34:54.837Z  group.user_membership.add        SUCCESS  actor=elisha.ebenezer@eeworx.dev target=wkshp-java.member...
2026-11-26T19:34:54.347Z  user.lifecycle.create            SUCCESS  ...
2026-11-26T19:34:49.834Z  user.lifecycle.delete.completed  SUCCESS  ...
```

### 4.7 Error handling (15 min)

Tools: folder **7** · `cheatsheet errors`. Every Okta error body has `errorCode`, `errorSummary`, `errorLink`,
`errorId` (quote it to Okta support) and `errorCauses[]` (field-level detail).

| HTTP | errorCode | Trigger in this pack | What the client should do |
|---|---|---|---|
| 400 | E0000001 | invalid email / duplicate login (7.4, 7.5) | show `errorCauses`, don't retry |
| 400 | E0000003 | malformed JSON (7.8) | fix the client |
| 400 | E0000031 | unsupported `filter` (7.6) | use `search` |
| 400 | E0000037 | `limit=abc` (7.7) | fix the client |
| 401 | E0000011 | bad/revoked token (7.2) | get a new token; don't loop |
| 403 | E0000006 | scope/role doesn't allow it (demo: an OAuth token with only `okta.users.read`, then run 1.8; expect a 403) | fix scopes or the admin role |
| 404 | E0000007 | deleted user (1.15, 7.1) | treat as gone |
| 405 | E0000022 | `DELETE /api/v1/users` (7.3) | wrong method |
| 429 | E0000047 | too many requests (not triggered on purpose in the shared org) | wait until `X-Rate-Limit-Reset`, then retry with backoff |
| 400 | E0000001 `suspendUser` | suspend a STAGED user | invalid lifecycle transition: check `_links` first |

### 4.8 The same thing with the SDKs, and OAuth for Okta (30 min)

1. Node: `cd node-sdk && npm install`, then `list-users.mjs`, `search.mjs`, `create-staged-then-delete.mjs`,
   `groups.mjs`, `system-log-tail.mjs`. Every file documents its env vars at the top.
2. Java: `cd java-sdk`, `mvn -q compile exec:java -Dmain=lab.ListUsers` (then `CreateStagedUser`, `Groups`, `SystemLog`).
   See `java-sdk/README.md`.
3. Switch both to OAuth for Okta by exporting `OKTA_CLIENT_ID`, `OKTA_KEY_ID`, `OKTA_PRIVATE_KEY_FILE`, `OKTA_SCOPES`
   (no code change), or run `node-sdk/oauth-for-okta.mjs`. Then remove `okta.groups.read` from `OKTA_SCOPES` and run
   `groups.mjs`: see where it fails.
4. Compare: Node `for await (const u of await client.userApi.listUsers())` and Java `userApi.listUsersPaged(...)` hide the
   Link header; `listUsers(...)` in Java returns one page only.

---

## Trainer notes

- **Active-user cap.** Nothing in this pack activates users. If a participant brings back the deck's activate/suspend
  steps, the create succeeds and activation fails (or worse, consumes the last licence). Clean-up of leftovers:
  `node ../tools/cleanup-shared-org.mjs --prefix <px>` (dry run) then `--apply`.
- **SSWS vs OAuth for Okta**: make the point with the table above. SSWS tokens inherit *all* the creating admin's power
  and live until revoked; OAuth tokens are 1 h, scoped, and tied to a service app you can disable. Revoke any
  `{px}-lab-ssws` tokens at the end of the day.
- **Scopes x admin role**: scopes limit *kinds* of calls, the role limits *which resources*. Both must allow the call.
  Request exactly the scopes a script needs; asking for one the app wasn't granted fails the whole token request.
- **Rate limits**: per endpoint family and per org (with per-app shares for OAuth service apps). Everyone in the class
  shares the same buckets, so the headers reflect the whole room. Observed on this org: `/api/v1/users` limit 300/min;
  `/api/v1/groups` dropped to 240 remaining after a few class runs. Never retry a 429 in a tight loop: wait for
  `X-Rate-Limit-Reset`. Both SDKs retry 429s for you with a small default retry budget (Node `DefaultRequestExecutor`, Java `okta.client.rateLimit.maxRetries`).
- **Pagination**: cursor-based, follow `Link: rel="next"` until it's absent. Never compute offsets. The maximum `limit`
  differs per endpoint (200 for users, 1000 for the System Log). The System Log *polling* query always returns `next`.
- **search vs filter vs q**: see the 4.2 table. `search` is the most expressive but is eventually consistent (seconds).
  Use `filter=lastUpdated gt "..."` for incremental sync, `q` only for type-ahead.
- **Eventual consistency**: seen live while testing this pack: group membership list empty for 1-2 s after the PUT,
  search results lagging after create/delete, System Log events arriving a few seconds late. Code must tolerate it
  (retry reads, don't assert immediately). 2.6 and the SDK group samples retry on purpose.
- **Side effects you will see in the log**: creating a STAGED user in this org also logs `application.user_membership.add`
  (Everyone-assigned apps) and an MFA factor event. They disappear with the delete.
- **PUT vs POST on users**: POST = partial; PUT = full replace (clears omitted profile fields). Classic bug.
- **Deleting users** always takes two calls (deactivate, then delete); a `DELETE` on an active user only deactivates it.

## Test status (26 Nov 2026, live org trial-9871328, SSWS token)

- Postman/newman 6.2.3: folders 0.1-0.2 and 1-7 pass (all assertions green), including STAGED user create/delete,
  temporary group + membership + INACTIVE rule create/delete. Everything created was deleted in the same run.
- Postman 0.3 (OAuth for Okta): verified end to end on 30 Nov 2026 with the class service app: token 200, 0.4 and
  folders 5 and 6 pass in `authMode=oauth` except 6.5 (`/apps` -> 403, scope not granted, expected).
- Node SDK 7.3.0 on Node 24: all samples run live. `oauth-for-okta.mjs`, `list-users.mjs` and
  `system-log-tail.mjs` also run in OAuth mode against the class service app (30 Nov 2026).
- Java SDK 25.0.6 on JDK 21 / Maven 3.9.9: `ListUsers`, `CreateStagedUser`, `Groups`, `SystemLog` run live.
  `ListUsers` also runs in OAuth mode against the class service app (30 Nov 2026).
- curl cheat sheet: every section run live (`apps` needs `APP_ID` when you have no `{px}-` app; `authz` needs `AS_ID`).
