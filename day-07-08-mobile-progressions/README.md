# Days 7-8: the mobile app, step by step (Android, Kotlin)

Days 7 and 8 are both about native mobile apps, so they share **one Android app that grows one commit at a time**,
numbered on from Day 6 (Steps 12-17). Day 7 (Steps 18-22) builds sign-in, the API call, the biometric lock and
Native SSO; Day 8 (Steps 23-25) adds refresh-token rotation, native MFA with Direct Authentication and the capstone.

It follows Labs 7.1-7.4 and 8.1-8.3 of the participant guide, using the same SDK, versions, package name and
redirect URI as [`../day07-android-signin`](../day07-android-signin) (Okta Mobile Kotlin SDK, BOM 3.2.0;
`com.example.oktalab:/login`). The access token it gets is the one the Day 5 **orders API**
([`../day-05-resource-server-progressions`](../day-05-resource-server-progressions)) accepts, so the mobile app calls
the same `/whoami` and `/api/orders` the SPA called on Day 5.

**Stack:** Android Gradle Plugin 9.4.1, Gradle 9.6.1, Kotlin 2.4 (built into AGP), compileSdk 37, minSdk 26,
Java 17+, Okta Mobile Kotlin SDK (BOM 3.2.0), OkHttp 5.4.0, androidx.biometric 1.4.0-alpha07.

> This README grows with the code. At this commit it covers **Steps 18 to 19**.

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

Steps 18-22 are Day 7; Steps 23-25 (Day 8) follow.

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

## Tests at Step 19

| Test class | Tests | Covers |
|---|---|---|
| `LabConfigTest` | 6 | config checks (Step 18) |
| `TokenClaimsTest` | 5 | claim parsing, expiry (Step 19) |

**Run:** `sh gradlew testDebugUnitTest`. The expected result is 11 tests, 0 failures, and no Okta calls.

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

## Device smoke test (trainer)

The unit tests run without a device; these need a phone or an emulator with Chrome and a fingerprint enrolled.

| # | Step | Do | Pass when |
|---|---|---|---|
1 | 18 | launch with placeholder `local.properties` | the screen lists what to fix; no crash |
2 | 19 | Sign in (browser, PKCE) as Sam | Custom Tab opens, returns to the app, "Signed in", refresh token: true |
3 | 19 | Show token claims | `aud: api://orders`, `cid` = native app, `/userinfo` claims |
4 | 19 | Sign out, sign in again | Okta asks for the password again |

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
