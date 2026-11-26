# Day 4: okta-sdk-java samples

okta-sdk-java **25.0.6** (`okta-sdk-api` + `okta-sdk-impl`), JDK 17+, Maven 3.9+.

```bash
export OKTA_DOMAIN=https://{yourOktaDomain}
export OKTA_API_TOKEN=...          # SSWS, or the OAuth vars below
export PX=jd                       # your prefix

mvn -q compile exec:java -Dmain=lab.ListUsers          # one page with listUsers(), all pages with listUsersPaged()
mvn -q compile exec:java -Dmain=lab.CreateStagedUser   # STAGED user -> get by login -> partial update -> deactivate -> delete
mvn -q compile exec:java -Dmain=lab.Groups             # temp group + STAGED member, list (with retry), remove, delete all
HOURS=2 mvn -q compile exec:java -Dmain=lab.SystemLog  # bounded query; FILTER='eventType eq "user.lifecycle.create"' Q=$PX
```

OAuth for Okta instead of SSWS (no code change, see `Okta.java`):
```bash
export OKTA_CLIENT_ID=0oa... OKTA_KEY_ID=... OKTA_PRIVATE_KEY_FILE=$PWD/private-key.pem
export OKTA_SCOPES="okta.users.read okta.users.manage okta.groups.read okta.groups.manage okta.logs.read"
```
`Clients.builder().setAuthorizationMode(AuthorizationMode.PRIVATE_KEY).setClientId(..).setKid(..).setScopes(..).setPrivateKey(path)`
signs the `private_key_jwt` assertion and caches the Bearer token.

Notes
- The org is at its active-user cap: `UserBuilder...setActive(false)` creates STAGED users only. Clean-up is
  `UserLifecycleApi.deactivateUser` then `UserApi.deleteUser`.
- Generated API methods take every query parameter positionally (pass `null` for the ones you don't use); the parameter
  order is in each sample's comments. `...Paged(...)` methods return a lazy `Iterable` that follows `Link: rel="next"`.
- Errors are `com.okta.sdk.resource.client.ApiException`: `getCode()` is the HTTP status and `getResponseBody()` holds
  Okta's JSON (`errorCode`, `errorSummary`, `errorId`, `errorCauses`).
- slf4j-simple prints an INFO line or two per run; that's expected.
