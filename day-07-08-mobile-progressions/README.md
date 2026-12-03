# Days 7-8: the mobile app, step by step (Android, Kotlin)

Days 7 and 8 are both about native mobile apps, so they share **one Android app that grows one commit at a time**,
numbered on from Day 6 (Steps 12-17). Day 7 (Steps 18-22) builds sign-in, the API call, the biometric lock and
Native SSO; Day 8 (Steps 23-25) adds refresh-token rotation, native MFA with Direct Authentication and the capstone.

It follows Labs 7.1-7.4 and 8.1-8.3 of the participant guide, using the same SDK, versions, package name and
redirect URI as [`../day07-android-signin`](../day07-android-signin) (Okta Mobile Kotlin SDK, BOM 3.2.0;
`com.example.oktalab:/login`). The access token it gets is the one the Day 5 **orders API**
([`../day-05-resource-server-progressions`](../day-05-resource-server-progressions)) accepts, so the mobile app calls
the same "who am I" and `/api/orders` endpoints the SPA called on Day 5 (on the lab API, who-am-I lives at
`/api/authz/whoami`).

**Stack:** Android Gradle Plugin 9.4.1, Gradle 9.6.1, Kotlin 2.4 (built into AGP), compileSdk 37, minSdk 26,
Java 17+, Okta Mobile Kotlin SDK (BOM 3.2.0), OkHttp 5.4.0, androidx.biometric 1.4.0-alpha07.

> This README grows with the code. At this commit it covers **Steps 18 to 29**.

## How to follow along

Every step is one commit on the `progressions` branch, and each commit message starts with `Step NN:`.
One branch holds every day: Day 5 (Steps 01-11), Day 6 (Steps 12-17), then this folder.

```bash
git clone https://github.com/EEWorx-Dev/okta-lab-examples.git
cd okta-lab-examples
git checkout progressions
git log --oneline --reverse -- day-07-08-mobile-progressions   # one line per step

# Jump to a step (detached HEAD) by its message, no SHA needed:
git checkout $(git log progressions --format=%h --grep='^Step 21:')
cd day-07-08-mobile-progressions
cp local.properties.example local.properties                   # then fill in your values

git show <sha> -- day-07-08-mobile-progressions                 # what one step changed
git checkout progressions                                       # back to the latest step
```

**Build and test any step (no emulator needed):**

```bash
sh gradlew assembleDebug testDebugUnitTest     # or: chmod +x gradlew once, then ./gradlew ...
```

`gradlew` here reuses the Gradle wrapper of `../day07-android-signin` (same Gradle 9.6.1), so keep both folders
side by side, as they are in the repository. In Android Studio just open this folder: it reads
`gradle/wrapper/gradle-wrapper.properties` and needs nothing else.

The unit tests are plain JVM tests (JUnit 4, OkHttp MockWebServer). They cover the logic that has no screen:
config checks, claim parsing, the API client, the biometric decisions, Native SSO, refresh rotation, Direct
Authentication and sign-out. **No test calls Okta.** Sign-in itself needs a device or emulator (see
[Device smoke test](#device-smoke-test-trainer)).

**Never commit `local.properties`** (it's git-ignored). There is no client secret anywhere in this app: native apps
are public clients and prove themselves with PKCE instead.

## Steps at a glance

| Step | Day | What you learn | Files touched | Try it | Expected |
|---|---|---|---|---|---|
| [18](#step-18-empty-kotlin-app-and-checked-configuration) | 7 | Project layout, `local.properties` to `BuildConfig`, failing fast on a bad config | whole skeleton, `config/LabConfig`, `LabConfigTest` | run the app without `local.properties` | a list of what to fix, no crash |
| [19](#step-19-browser-sign-in-with-pkce-okta-kotlin-sdk) | 7 | Authorization Code + PKCE in a Custom Tab with the Okta SDK, encrypted token storage | `LabApplication` (new), `MainActivity`, `auth/TokenClaims`, `TokenClaimsTest`, manifest, layout, `app/build.gradle.kts` | Sign in, then Show token claims | `aud: api://orders`, your `scp`, `/userinfo` claims |
| [20](#step-20-call-the-orders-api-with-the-access-token) | 7 | Bearer tokens against the Day 5 resource server, reading 401 vs 403 | `api/OrdersApiClient` (new), `OrdersApiClientTest`, `MainActivity`, layout | GET /api/authz/whoami, GET /api/orders | `200` with your scopes; `403` without the permission |
| [21](#step-21-biometric-unlock-of-the-stored-tokens) | 7 | A biometric-gated Keystore key; cancel, lockout, changed biometrics | `auth/BiometricPolicy` (new), `BiometricPolicyTest`, `LabApplication`, `MainActivity` | `requireBiometric=true`, reinstall, reopen | prompt before tokens are read |
| [22](#step-22-native-sso-token-exchange-end-of-day-7) | 7 | Native SSO: `device_sso`, `device_secret`, token exchange for a second app | `auth/NativeSso` (new), `NativeSsoTest`, `MainActivity` | Native SSO button | app 2 tokens: same `sub`, different `cid`, no prompt |
| [23](#step-23-refresh-token-rotation-and-reuse-detection) | 8 | Refresh before expiry, one refresh at a time, 401 retry once, reuse detection | `auth/TokenKeeper`, `auth/RefreshTokenReplay` (new), 2 tests, `MainActivity` | Refresh now; 5 at once; reuse the old one | rotated: yes; 1 refresh for 5 callers; `invalid_grant` + `detect_reuse` |
| [24](#step-24-native-mfa-with-direct-authentication) | 8 | Your own sign-in screen: password, `mfa_required`, Okta Verify push polling, OTP | `auth/DirectAuthClient` (new), `DirectAuthClientTest`, `MainActivity`, layout | password, then Push | `mfa_required`, then tokens with `amr` containing `mfa` |
| [25](#step-25-capstone-wiring-and-the-web-alternative-firstbank) | 8 | The capstone end to end; an ordered, verified sign-out; the web alternative | `auth/Capstone` (new), `CapstoneTest`, `MainActivity`, layout | Capstone checklist, Sign out cleanly | 6 boxes ticked; next launch shows Signed out |
| [26](#step-26-password-sign-in-on-the-orders-server-no-browser) | 8 | Password sign-in in your own screen, against the **same** authorization server as the browser | `auth/DirectAuthClient`, `MainActivity`, layout, `app/build.gradle.kts` | Direct Auth: password | `403 mfa_required` (Password + another factor policy) |
| [27](#step-27-mfa-step-up-in-the-app-one-time-code) | 8 | MFA step-up in the app: `mfa_token`, a 6-digit code, expiry | `auth/MfaStepUp` (new), `MfaStepUpTest`, `MainActivity` | type the code, verify code | tokens, `amr` has `mfa` |
| [28](#step-28-the-same-storage-refresh-and-api-calls-without-a-browser) | 8 | Direct Auth tokens in the same encrypted storage: API, refresh, biometric, sign-out unchanged | `config/LabConfig`, `LabApplication`, `MainActivity`, `auth/Capstone`, 2 tests | `signInMode=direct`, sign in, GET /api/authz/whoami | `200`, `cid` = Lab Direct Auth |
| [29](#step-29-errors-and-policy-explained-by-your-app) | 8 | Your app now explains errors: wrong password/code, expired `mfa_token`, policy denial, setup mistakes | `auth/DirectAuthErrors` (new), `DirectAuthErrorsTest`, `auth/DirectAuthClient`, `MainActivity` | wrong password, wrong code, wait 5 min | the messages in the Step 29 table |

## Day 7: sign in, call the API, lock it, share it

## Step 18: empty Kotlin app and checked configuration

**What changed.** A one-screen Android app with no Okta code yet: Gradle files, the manifest, `MainActivity`, and
`config/LabConfig.kt`. `app/build.gradle.kts` copies each value from `local.properties` into a `BuildConfig` field;
`LabConfig.validate()` checks them before anything talks to Okta:

- `issuer` is `https://` and an authorization server URL (`/oauth2/{id}`), with no trailing `/`;
- `clientId` is set (not the `{MOBILE_CLIENT_ID}` placeholder);
- both redirect URIs use one **reverse-domain custom scheme** (`com.example.oktalab:/login`), never `https://`;
- `scopes` include `openid`; `ordersApiBase` is `https://`.

**Run it.** `cp local.properties.example local.properties`, fill in your issuer and client ID, install the app.

**Try this.**
1. Run it once with the placeholders still in `local.properties`: the screen lists what to fix instead of crashing later inside the SDK.
2. Change `signInRedirectUri` to `https://localhost/callback`. Why can't a native app use an `https` redirect here? (Hint: who would receive it?)

**Tests:** `LabConfigTest` (6).

## Step 19: browser sign-in with PKCE (Okta Kotlin SDK)

**What changed.** The Okta Mobile Kotlin SDK (BOM 3.2.0) arrives, set up exactly like `../day07-android-signin`:

- `LabApplication` builds an `OAuth2Client` from issuer + client ID (no secret: public client) and a
  `TokenCredentialManager` that keeps tokens in Room, encrypted with an Android Keystore key.
- `MainActivity.signIn()` calls `WebAuthentication.login(...)`. The SDK creates `state`, `nonce` and a PKCE
  `code_verifier`, sends only its S256 hash (`code_challenge`) in a Chrome Custom Tab, receives
  `com.example.oktalab:/login?code=...`, and redeems the code together with the `code_verifier`.
  Lab 7.1 did exactly this by hand with `tools/pkce.sh` and curl.
- `manifestPlaceholders["webAuthenticationRedirectScheme"]` registers the redirect activity for `com.example.oktalab`.
- `auth/TokenClaims` reads the claims of the access and ID tokens for the screen. It never verifies signatures (the SDK
  validated the ID token; the API validates the access token) and never shows a token.
- A basic **Sign out** (end browser session, revoke the refresh token, delete the local copy); Step 25 hardens it.

**Run it.** Fill in `issuer` (the authorization server that issues `api://orders` tokens) and `clientId`
({px}-Lab Mobile). Install on an emulator with Chrome (API 26+) and tap **Sign in (browser, PKCE)**.

**Try this.**
1. **Show token claims + /userinfo**: the access token has `aud: api://orders`, `cid` = your native app, and `scp`.
2. Sign out, sign in again: Okta asks for the password again, because sign-out also ended the browser session.
3. Lab 7.2 stretch: change the scheme of `signInRedirectUri` to one Okta doesn't know and read the error page.

**Tests:** `TokenClaimsTest` (5): claim types, `scp` as array or string, expiry maths, junk input.

## Step 20: call the orders API with the access token

**What changed.** `api/OrdersApiClient` sends `Authorization: Bearer <access token>` to the Day 5 orders API
(`ordersApiBase`, default `https://api.okta-lab.eeworx.dev`) and explains the answer:

| Answer | Meaning | Where Day 5 decided it |
|---|---|---|
| `200` | token valid and allowed | Steps 03-08 |
| `401` + `WWW-Authenticate: Bearer error="invalid_token"` | the token itself was rejected: signature, `iss`, `aud`, `exp` | Step 03 |
| `403` (`insufficient_scope` or access denied) | valid token, but the scope or the user's permission is missing | Steps 04-08 |

The client asks for the token on every call through a function, so Step 23 can add refresh logic without changing it.
It reports network errors instead of throwing, and nothing it returns contains the token.

**Run it.** Sign in, then **orders-api: GET /api/authz/whoami** and **GET /api/orders**.

**Try this.**
1. `/api/authz/whoami` shows what the API made of your token: `SCOPE_*`, `PERM_*`, `ROLE_*` (Day 5 Step 09).
2. Remove `orders:read` from `scopes`, rebuild, sign in again: `/api/orders` now answers `403`, and `/whoami` still works. Why?
3. Sign in as a user without an orders group (Vishal on Day 5): which call fails, and with which status?

**Tests:** `OrdersApiClientTest` (6), against a MockWebServer: Bearer header, pretty JSON, 401 and 403 parsing,
no token = no request, network failure.

## Step 21: biometric unlock of the stored tokens

**What changed.** With `requireBiometric=true`, `LabApplication` creates the token key as **biometric-gated**:
`AndroidTokenEncryptionHandler(requireBiometric = true, userAuthenticationTimeout = biometricTimeoutSeconds, promptInfo = ...)`.
Android then refuses to decrypt the stored tokens until a fingerprint or face check passes. Reading the credential is
what shows the prompt, so the app reads it on launch and from the **Unlock** button.

`auth/BiometricPolicy` holds the decisions, so they are unit-tested:

| Situation | What the app does |
|---|---|
| `canAuthenticate` says none enrolled / no hardware | tells you before you rely on it (Lab 7.3 stretch: the SDK doesn't check) |
| user cancels the prompt | keeps the tokens, offers Unlock again |
| too many attempts (lockout) | wait, or unlock the device with its PIN first |
| **enrolled biometrics changed** | Android has permanently invalidated the key: the tokens can never be decrypted. **Reset local tokens**, sign in again |

With the SDK's KMP storage nothing is deleted automatically after invalidation; the app must remove the rows itself,
which is what **Reset local tokens** does.

**Run it.** In `local.properties` set `requireBiometric=true`. **Uninstall the app first** (the key is created once,
with or without the biometric rule), then install, sign in, close and reopen. On an emulator: set a screen lock,
enroll a fingerprint, and touch the sensor in Extended controls > Fingerprint (or `adb -e emu finger touch 1`).

**Try this.**
1. Cancel the prompt once. What does the screen say, and are the tokens still there?
2. `biometricTimeoutSeconds=0` (a prompt for every read) versus `5` (one prompt opens a 5-second window). Which suits an API call that also refreshes?
3. Add a second fingerprint in Settings and reopen the app: the key is invalidated. Reset, then sign in again.

**Tests:** `BiometricPolicyTest` (6).

## Step 22: Native SSO token exchange (end of Day 7)

**What changed.** Lab 7.4 in the app. When app 1 signs in with scope `device_sso` (plus `openid offline_access`),
Okta returns a **`device_secret`** next to the tokens. A second native app from the same vendor on the same device can
exchange app 1's `id_token` + `device_secret` for **its own** tokens, with no browser and no password:

```
POST {issuer}/v1/token
  client_id=<app 2>   grant_type=urn:ietf:params:oauth:grant-type:token-exchange
  subject_token=<id_token>      subject_token_type=urn:ietf:params:oauth:token-type:id_token
  actor_token=<device_secret>   actor_token_type=urn:x-oath:params:oauth:token-type:device-secret
  scope=openid offline_access orders:read   audience=api://orders
```

The app sends this with the SDK's `com.okta.oauth2.kmp.TokenExchangeFlow`, using a second `OAuth2Client` for
`sso2ClientId`. `auth/NativeSso` checks the preconditions first (device_sso granted? id_token and device_secret
present? a different app 2?) and proves the result on screen: **same `sub`, different `cid`**. App 2's tokens stay in
memory here; a real second app would keep them in its own encrypted storage. In real life both apps share the
`device_secret` through protected shared storage (same signing key / keychain group), never through logs or backups.

**Run it.** Add `device_sso` to `scopes`, set `sso2ClientId` ({px}-Lab Mobile 2), rebuild, sign in again, then tap
**Native SSO: get app 2 tokens**.

**Try this.**
1. Tap it before signing in again with `device_sso`: the precheck explains why it can't work yet.
2. Lab 7.4 stretch: revoke the device secret and repeat. What does app 2 get now?

**Tests:** `NativeSsoTest` (5): scopes, every precheck, the exact form of the Lab 7.4 curl, the result text.

**End of Day 7.** Tag your own checkout here if you like: `git tag my-day7-end`.

## Day 8: keep it fresh, native MFA, capstone

## Step 23: refresh-token rotation and reuse detection

**What changed.** Lab 8.1 in the app. With **Rotate token after every use**, every refresh returns a new refresh token
and the old one dies. If an old one ever comes back (grace period 0), Okta assumes it was stolen: it logs
`app.oauth2.as.token.detect_reuse` and **revokes the whole token family**, so even the newest refresh token fails.

An honest app triggers this most often by refreshing **twice in parallel** with the same refresh token (two API calls
that both notice the expired token). `auth/TokenKeeper` prevents that and adds the deck's expiry handling:

1. **refresh before expiry:** `accessToken()` refreshes when `exp` is less than 60 s away, instead of waiting for a 401;
2. **single flight:** one refresh at a time; callers that waited share its result;
3. **401 = refresh once, retry once,** never a loop (`callWithRetry`);
4. **`invalid_grant` = stop:** delete the local credential and ask the user to sign in.

API calls now go through the keeper. The screen shows whether each refresh **rotated** the refresh token by comparing
short SHA-256 fingerprints, never the tokens. `auth/RefreshTokenReplay` is a classroom demo: it sends the previous
(rotated-out) refresh token to `/v1/token` again, like an attacker with a copy.

**Run it.** In Okta set rotation on {px}-Lab Mobile with grace period **0** and a 5-minute access token (see below).
Sign in, then:

**Try this.**
1. **Refresh now** a few times: `rotated: yes` each time.
2. **5 refreshes at once:** `1 refresh sent to Okta`. (Remove the mutex in `TokenKeeper.refresh` and try again with grace 0: what happens?)
3. **Demo: reuse the OLD refresh token:** `invalid_grant`. Then **Refresh now:** it fails too, and the app asks you to sign in. Find `detect_reuse` in the System Log (filter `eventType eq "app.oauth2.as.token.detect_reuse"`).
4. Set the grace period back to 30 s and repeat step 3: the old token is accepted inside the window.

**Tests:** `TokenKeeperTest` (8): fresh token, skew window, 10 concurrent callers = 1 refresh, 401 retry once,
`invalid_grant`, no refresh token, error mapping, fingerprints. `RefreshTokenReplayTest` (3).

## Step 24: native MFA with Direct Authentication

**What changed.** Lab 8.2 in the app: your **own** sign-in screen, no browser. `auth/DirectAuthClient` makes the same
calls as the lab's curl, on the **org** authorization server (`https://{yourOktaDomain}/oauth2/v1/...`) with its own
native app ({px}-Lab Direct Auth):

| Button | Request | Typical answer |
|---|---|---|
| Direct Auth: password | `POST /v1/token grant_type=password` | `403 mfa_required` + `mfa_token` (or tokens straight away with a password-only policy) |
| Direct Auth: Okta Verify push | `POST /v1/challenge channel_hint=push`, then poll `grant_type=http://auth0.com/oauth/grant-type/mfa-oob` | `oob_code` + `interval`; `authorization_pending` until you approve; then tokens |
| Direct Auth: verify code | `POST /v1/token grant_type=http://auth0.com/oauth/grant-type/mfa-otp` | tokens, or `invalid_grant` for a wrong code |

Polling waits `interval` seconds, adds 5 s on `slow_down`, and gives up when the challenge expires. If Okta shows a
number challenge, the screen tells you which number to pick (`binding_code`). The password field is cleared after
sending, and `TokenSet` / `MfaRequired` have redacted `toString()`s so tokens can't leak into logs.
The ID token's `amr` shows how you signed in (for example `pwd mfa okv`).

Compare with Step 19: here **your app** handles the password and every MFA screen, and a new authenticator means new
app code. The browser redirect gets all of that, plus passkeys and policy changes, for free. That trade-off is the
Lab 8.2 stretch question. The SDK module `com.okta.kotlin:okta-direct-auth` (1.1.0 in BOM 3.2.0) wraps the same protocol.

**Run it.** Set `directAuthClientId`. Enter Sam's username and password, tap **password**, then **Okta Verify push**
and approve on the phone (or type a code and tap **verify code**).

**Try this.**
1. With an app sign-in policy that is password-only, the password call returns tokens directly. With Password + Another factor you get `mfa_required`.
2. A user with no enrolled second factor gets `invalid_grant ... denied by sign on policy` instead of `mfa_required`.
3. Wait without approving: watch `authorization_pending`, then the expiry.

**Tests:** `DirectAuthClientTest` (7), against a MockWebServer: mfa_required, push + 2 pending polls + tokens,
slow_down back-off, expiry, OTP success and failure, the policy-denial hint, non-JSON answers.

## Step 25: capstone wiring and the web alternative (FirstBank)

**What changed.** Lab 8.3, wired together. **Capstone checklist** ticks each part from what the app has really seen:

1. sign in with PKCE (Step 19); 2. lock it with `requireBiometric=true` (Step 21); 3. keep it fresh: a refresh rotated
the refresh token (Step 23); 4. pass MFA: the ID token's `amr` contains `mfa`; 5. use it: orders-api answered `200`
(Step 20); 6. sign out cleanly.

**Sign out cleanly** is now `auth/SignOutPlan`, three different things in a fixed order, then a check:

| Order | Step | If you skip it |
|---|---|---|
| 1 | end the Okta browser session (`logoutOfBrowser`, needs the ID token) | next sign-in is silent SSO, no password |
| 2 | revoke the refresh token at Okta | a copied refresh token keeps working |
| 3 | delete the local credential (always runs, even if 1 or 2 failed) | the app still looks signed in |
| 4 | verify that no credential is stored | you only *think* you signed out |

For the capstone's MFA part (guide step 5), make the app sign-in policy of {px}-Lab Mobile require
**Password + Another factor** and finish it in the Custom Tab with Okta Verify; Direct Authentication (Step 24) is the
native alternative.

**Run it.** Set `requireBiometric=true` (uninstall first), a 5-minute access token and rotation as in Step 23, then do
the six items in order and open **Capstone checklist**. Close and reopen the app after signing out: it shows Signed out.

**Debug round (guide step 7).** Your partner changes one thing (a redirect URI, an assignment, a scope, an
access-policy rule). Each step of this app reports the Okta error instead of failing silently: read it, then the System Log.

**Tests:** `CapstoneTest` (6): order of the sign-out steps, local delete despite Okta failures, skipped steps,
exceptions, verification, the checklist.

### Not on Android? The web capstone: FirstBank (embedded login + passkeys)

The same "build your own sign-in" choice exists on the web. **FirstBank** is a white-label banking web app on its own
domain, **https://fb.eeworx.dev**, that signs users in with an **embedded login** (its own screens on the Okta Identity
Engine SDK instead of redirecting to Okta) and supports **passkeys**. Its code is on the branch
[`add-day06-bank-embedded`](https://github.com/EEWorx-Dev/okta-lab-examples/tree/add-day06-bank-embedded/day06-bank-embedded)
(folder `day06-bank-embedded`; the branch name predates the move to Day 8).

| Capstone item | Android (this folder) | FirstBank (web) |
|---|---|---|
| Sign in | browser redirect + PKCE (Step 19), or Direct Auth (Step 24) | embedded login on the Identity Engine SDK |
| Pass MFA | Okta Verify in the Custom Tab, or Direct Auth push/OTP | Okta Verify or a passkey on the bank's own domain |
| Lock it / keep it fresh | biometric key (Step 21), rotation (Step 23) | session + token refresh in the web app |
| Sign out cleanly | `SignOutPlan` (Step 25) | end the Okta session, revoke, clear the app session |

Pick either for the capstone presentation: the questions are the same (who draws the sign-in screens, where the tokens
live, how they stay fresh, and what "signed out" really means).

## Day 8, part 2: take the browser out of the sign-in path (Steps 26-29)

Step 24 showed the Direct Authentication protocol on the **org** authorization server, with the tokens kept in memory.
Those tokens can't call the orders API (wrong issuer and audience), so they never met the rest of the app. Steps 26-29
make Direct Authentication **the** way this app signs in: same issuer, same scopes, same encrypted storage, same
TokenKeeper, same API calls as Days 7-8 so far. Only the sign-in screen changes: it is yours now, not a Custom Tab.

## Step 26: password sign-in on the Orders server, no browser

**What changed.** `directAuthBaseUrl` now defaults to the **issuer** (the Orders authorization server), not the org
server, and the password call asks for the app's own `scopes` (minus `device_sso`). The form is checked before any
request, and the password field is cleared as soon as it is read.

```
POST {issuer}/v1/token
  client_id={directAuthClientId}&grant_type=password&username=...&password=...
  &scope=openid profile email offline_access orders:read
```

With the Lab Direct Auth app's policy (Password + another factor) the answer is

```
HTTP 403  {"error":"mfa_required","error_description":"Verify with an additional authenticator ...","mfa_token":"..."}
```

and a wrong password is `HTTP 400 invalid_grant` "The credentials provided were invalid."

**Why the Orders server.** The orders API trusts one issuer and one audience (`api://orders`, Day 5). Direct
Authentication works on custom authorization servers too, as long as the server's access policy rule lists the Direct
Auth grants (Advanced > Okta direct auth API grants: Resource Owner Password, MFA OTP, MFA OOB). The Lab Direct Auth app
has its own policy on the Orders server ("Direct Auth - read only"), so the browser apps' rule is untouched.

**Okta setup (trainer).** Native app **Lab Direct Auth**: grants Resource Owner Password, Refresh Token, MFA OTP,
MFA OOB; no redirect URIs needed; assigned to Everyone; app sign-in policy **Lab Direct Auth - password + OTP**
(Password + another factor). Orders server: policy **Direct Auth - read only** (this client only), rule with grants
`password`, `mfa-otp`, `mfa-oob` and scopes `openid profile email offline_access orders:read`.

**Run it.** Set `directAuthClientId`, rebuild, type the username and password, tap **Direct Auth: password**:
`mfa_required`. System Log: `app.oauth2.as.token.grant` FAILURE with reason `mfa_required`.

**Tests:** `DirectAuthClientTest` (+2): the request goes to `{issuer}/v1/token` with the app's scopes and no
`device_sso`; an incomplete form never reaches Okta.

## Step 27: MFA step-up in the app (one-time code)

**What changed.** `auth/MfaStepUp.kt` (new) holds the `mfa_token` from Step 26 as a `PendingMfa`: memory only,
redacted `toString()`, and an expiry (about 5 minutes) so the app asks for the password again instead of sending a
dead token. The code is checked locally first (6 digits), so a typo costs no request. The OTP and push calls now send
the app's scopes too, so `offline_access` brings a refresh token.

```
POST {issuer}/v1/token
  client_id=...&grant_type=http://auth0.com/oauth/grant-type/mfa-otp&mfa_token=...&otp=123456
  &scope=openid profile email offline_access orders:read
-> 200 {"token_type":"Bearer","expires_in":3600,"access_token":"...","refresh_token":"...","id_token":"...","scope":"..."}
```

A wrong code is `400 invalid_grant` "The 'otp' provided is either empty or incorrect" and the same `mfa_token` can
be used again for the right code. The ID token's `amr` is `["google_otp","mfa","pwd"]` with Google Authenticator.

**What the user needs.** An authenticator that is already enrolled: Google Authenticator (TOTP) or Okta Verify.
Direct Authentication **cannot enroll** a factor; a user with nothing enrolled gets a policy error (Step 29).
Push (`mfa-oob`, Step 24's polling) also works, but only for a user enrolled in Okta Verify.

**Run it.** Password (Step 26), then type the code from the authenticator app and tap **Direct Auth: verify code**.
System Log: `user.authentication.auth_via_mfa` SUCCESS, then `app.oauth2.as.token.grant.access_token`,
`.refresh_token`, `.id_token` SUCCESS. A wrong code logs `app.oauth2.as.token.grant` FAILURE `direct_auth_invalid_otp`.

**Tests:** `MfaStepUpTest` (4): expiry, redaction, code format, the prompt.

## Step 28: the same storage, refresh and API calls, without a browser

**What changed.** One new setting, `signInMode=direct`, and the browser is out of the sign-in path:

- `LabConfig.activeClientId` is the Lab Direct Auth app in direct mode, and `LabApplication.client` is built with it.
  Refresh tokens are bound to the client that received them, so storage, refresh and revoke must use that client.
- After `mfa-otp` (or push) succeeds, `TokenSet.toTokenData()` turns the tokens into the SDK's `TokenData` and they go
  into **the same** `TokenCredentialManager` as Step 19: encrypted with the Keystore key (biometric-gated with
  `requireBiometric=true`, Step 21) and set as the default credential.
- Nothing else changes: **orders-api** buttons (Step 20), **Refresh now** / single flight / reuse demo (Step 23, the app
  has Rotate + 30 s grace), **Show token claims**, and **Sign out cleanly** (Step 25) all work on these tokens. Sign-out
  skips "End Okta browser session" (there was no browser), then revokes and deletes as before.
- **Sign in (browser, PKCE)** now explains that this build signs in inside the app.

| | Day 7 (browser) | Day 8 (direct) |
|---|---|---|
| Who draws the sign-in screen | Okta, in a Custom Tab | this app |
| Client | Lab Mobile (Authorization Code + PKCE) | Lab Direct Auth (Password, MFA OTP/OOB, Refresh) |
| Authorization server | Orders server, `aud=api://orders` | the same |
| Token storage, biometric, refresh, API | Steps 19-23 | **the same code** |
| New authenticator, passkeys, policy changes | free (Okta's page) | new app code each time |

**Run it.** Sign out cleanly first (stored tokens belong to the old client), set `signInMode=direct`, rebuild.
Password, code, then **orders-api: GET /api/authz/whoami**: `200` with `cid` = Lab Direct Auth.

**Tests:** `LabConfigTest` (+1, direct mode picks the Direct Auth client and needs its ID), `CapstoneTest` (+1, the
sign-out skips the browser step and the checklist says "no browser").

## Step 29: errors and policy, explained by your app

**What changed.** With the browser, Okta's page explained a wrong password or a policy denial. With your own screen,
your app must. `auth/DirectAuthErrors` (new) maps each answer to a message for the user, a fix for the developer, the
System Log entry to look for, and whether the `mfa_token` is dead (start again with the password) or still usable.

| Answer (seen live on the lab org) | When | The app says | System Log |
|---|---|---|---|
| `400 invalid_grant` "The credentials provided were invalid." | password | Wrong username or password | `app.oauth2.as.token.grant` FAILURE `invalid_password_credentials` |
| `403 mfa_required` + `mfa_token` | password | Password OK, enter the code (Step 27) | `policy.evaluate_sign_on` CHALLENGE, `app.oauth2.as.token.grant` FAILURE `mfa_required` |
| `400 invalid_grant` "The 'otp' provided is either empty or incorrect" | code | Wait for the next code, try again (same `mfa_token`) | FAILURE `direct_auth_invalid_otp` |
| `403 access_denied` "... has expired. Use a new 'mfa_token'" | code / push | Start again with the password | FAILURE `direct_auth_expired_token` |
| `401 access_denied` "Policy evaluation failed for this request" | code | Signed in, but this app may not get these permissions | `user.authentication.auth_via_mfa` SUCCESS, then FAILURE `no_matching_policy` |
| `403 access_denied` "The required authenticator cannot be used" | push | No Okta Verify: use the code | (challenge refused) |
| `400 authorization_pending` / `slow_down` / `expired_token` | push polling | Waiting / slower / expired | none while pending |
| `400 unauthorized_client` "not authorized to use the provided grant type" | any | App not set up for in-app sign-in (grant missing, or the browser app's ID) | FAILURE `unauthorized_client` |
| `400 invalid_client` (Okta API shape: `errorCode`/`errorSummary`) | any | `directAuthClientId` is wrong | none |

Note the policy failure: the user **did** pass both factors (`auth_via_mfa` SUCCESS), and only then the authorization
server's access policy refused the client + grant + scopes. Ask for `orders:create` (not in the Direct Auth rule) to
see it.

**Tests:** `DirectAuthErrorsTest` (8), with the descriptions copied from the live answers above.

## Tests at Step 29

| Test class | Tests | Covers |
|---|---|---|
| `LabConfigTest` | 7 | config checks (Step 18), direct sign-in mode (Step 28) |
| `TokenClaimsTest` | 5 | claim parsing, expiry (Step 19) |
| `OrdersApiClientTest` | 6 | Bearer header, 401/403, no token, network error (Step 20) |
| `BiometricPolicyTest` | 6 | readiness, cancel, lockout, key invalidated (Step 21) |
| `NativeSsoTest` | 5 | prechecks, token-exchange form, result (Step 22) |
| `TokenKeeperTest` | 8 | skew, single flight, 401 retry once, invalid_grant (Step 23) |
| `RefreshTokenReplayTest` | 3 | reuse-detection demo request (Step 23) |
| `DirectAuthClientTest` | 9 | mfa_required, push polling, slow_down, expiry, OTP (Step 24); Orders server + scopes, form checks (Step 26) |
| `CapstoneTest` | 7 | sign-out order, verification, checklist (Step 25); no-browser sign-out (Step 28) |
| `MfaStepUpTest` | 4 | mfa_token expiry and redaction, code format (Step 27) |
| `DirectAuthErrorsTest` | 8 | live error answers mapped to messages, fixes, System Log (Step 29) |
| `IssuerUrlTest` | 1 | issuer used as-is |

**Run:** `sh gradlew testDebugUnitTest`. The expected result is 69 tests, 0 failures, and no Okta calls.

## Okta settings these steps expect

Use placeholders for your own org; never commit real values. Everything below is created in the Admin Console by
the participant (own `{px}-` objects) or, where marked, by the trainer (Super Admin). No step of this app creates
anything in Okta.

| Thing | From step | Value |
|---|---|---|
Native app **{px}-Lab Mobile** | 18 | OIDC > Native Application. Grant types **Authorization Code** + **Refresh Token**. Sign-in redirect `com.example.oktalab:/login`, sign-out redirect `com.example.oktalab:/logout`. No client secret (public client, PKCE required). Assign {px}-Sales (or the Day 5 demo users' groups). |
Sign-on policy | 18 | the app's Sign On tab: your {px}-Lab apps policy (Lab 1.2), not the org's phishing-resistant default |
Authorization server | 18 | the one that issues `aud = api://orders` tokens (the orders API trusts only that issuer). `issuer=https://{yourOktaDomain}/oauth2/{ordersAuthServerId}` |
Access policy rule | 19 | on that server: a rule covering {px}-Lab Mobile with Authorization Code + Refresh Token, scopes `openid profile email offline_access orders:read` (trainer, if it's the shared orders server) |
Orders API | 20 | Day 5's resource server, `ordersApiBase=https://api.okta-lab.eeworx.dev`; the user needs an orders group for `/api/orders` (Day 5 `permissions` claim) |
Native SSO (org feature) | 22 | `device_sso` listed on the server's Scopes tab (trainer checks the org feature) |
Second native app **{px}-Lab Mobile 2** | 22 | same settings, its own redirect URI; **Token Exchange** grant on **both** apps; same group and sign-on policy |
Policy rule for Native SSO | 22 | grant types (Advanced) include **Token Exchange**; scopes also allow `device_sso` |
Refresh token rotation | 23 | {px}-Lab Mobile > General > Refresh Token: **Rotate token after every use**, grace period **0 s** for the demo (back to 30 s after) |
Token lifetimes | 23 | in the policy rule: access token **5 minutes** for the demo |
Direct Auth app **{px}-Lab Direct Auth** | 24 | Native app; Grant type > Advanced: **Resource Owner Password**, **MFA OOB**, **MFA OTP** (Super Admin: trainer ticks them in the shared org). Assign {px}-Sales. Used on the **org** server `/oauth2/v1` |
Direct Auth sign-on policy | 24 | app sign-in policy {px}-Lab Direct Auth MFA: Password + Another factor; user enrolled in Okta Verify (Lab 3.2) |
Capstone MFA | 25 | {px}-Lab Mobile's app sign-in policy: Password + Another factor (completed in the Custom Tab with Okta Verify) |
Direct Auth on the Orders server | 26 | the Direct Auth app's grants as above (plus **Refresh Token**); on the Orders server a policy for this client only, rule grants (Advanced > Okta direct auth API grants) **Resource Owner Password**, **MFA OTP**, **MFA OOB**, scopes `openid profile email offline_access orders:read`. `directAuthBaseUrl` unset (= issuer) |
Enrolled second factor | 27 | the test user has **Google Authenticator** (or Okta Verify) enrolled already; Direct Auth can't enroll |
Refresh rotation for Direct Auth | 28 | Lab Direct Auth > Refresh Token: Rotate after every use (grace 30 s; 0 s for the reuse demo) |

## Device smoke test (trainer)

The unit tests run without a device; these need a phone or an emulator with Chrome and a fingerprint enrolled.

| # | Step | Do | Pass when |
|---|---|---|---|
1 | 18 | launch with placeholder `local.properties` | the screen lists what to fix; no crash |
2 | 19 | Sign in (browser, PKCE) as Sam | Custom Tab opens, returns to the app, "Signed in", refresh token: true |
3 | 19 | Show token claims | `aud: api://orders`, `cid` = native app, `/userinfo` claims |
4 | 19 | Sign out, sign in again | Okta asks for the password again |
5 | 20 | GET /api/authz/whoami, GET /api/orders | `200` with `SCOPE_orders:read`; `/api/orders` `403` for a user without the permission |
6 | 21 | `requireBiometric=true`, uninstall, install, sign in, reopen | prompt before "Unlocked"; Cancel keeps the tokens |
7 | 21 | enroll a second fingerprint, reopen | "Biometrics changed"; Reset local tokens; sign in works again |
8 | 22 | `device_sso` in scopes, sign in, Native SSO | same `sub`, different `cid`, no prompt |
9 | 23 | Refresh now x3; 5 refreshes at once | rotated: yes; "1 refresh sent to Okta" |
10 | 23 | Refresh now, Demo: reuse the OLD refresh token, Refresh now | `invalid_grant`, then "Sign in again"; `detect_reuse` in the System Log |
11 | 23 | wait 5+ minutes, GET /api/authz/whoami | still `200`: the keeper refreshed first |
12 | 24 | Direct Auth: password, then push; approve | `mfa_required`, number challenge if shown, then tokens with `amr` incl. `mfa` |
13 | 24 | Direct Auth: password, then a wrong code | `invalid_grant` |
14 | 25 | the six capstone items, then Capstone checklist | all six boxes ticked |
15 | 25 | Sign out cleanly, kill and reopen the app | four `[ok]` lines; reopened app shows Signed out; a refresh with the old token fails |
16 | 26 | `signInMode=direct`, Direct Auth: password | "Password OK ... mfa_required"; no Custom Tab |
17 | 27 | type the authenticator code, verify code | "Signed in WITHOUT a browser", `amr` has `mfa` |
18 | 28 | GET /api/authz/whoami, Refresh now, kill and reopen | `200`, `cid` = Lab Direct Auth; rotated: yes; reopened app shows Unlocked |
19 | 29 | wrong password; wrong code; wait 5+ min after the password, then a code | the three messages from the Step 29 table |

## Where this goes next

- Day 5 orders API: [`../day-05-resource-server-progressions`](../day-05-resource-server-progressions) (Steps 01-11)
- Day 6 hooks and automation: [`../day-06-hooks-automation-progressions`](../day-06-hooks-automation-progressions) (Steps 12-17)
- The original Day 7 lab app, kept as the guide references it: [`../day07-android-signin`](../day07-android-signin)
- Okta docs: [Sign in to a mobile app (Android)](https://developer.okta.com/docs/guides/sign-into-mobile-app-redirect/android/main/),
  [Unlock with biometrics](https://developer.okta.com/docs/guides/unlock-mobile-app-with-biometrics/),
  [Native SSO](https://developer.okta.com/docs/guides/configure-native-sso/main/),
  [Refresh tokens](https://developer.okta.com/docs/guides/refresh-tokens/),
  [Direct Authentication](https://developer.okta.com/docs/concepts/direct-authentication/),
  [okta-mobile-kotlin](https://github.com/okta/okta-mobile-kotlin)
