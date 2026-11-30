# Okta IAM Training: lab code pack (API & SDK track)

Private GitHub repository for the Okta IAM (API/SDK track) lab examples, currently **v1.7.1**.

- `OIDC-custom-claims-examples.md` — custom authorization server, claims, introspection, and refresh-token demos
- `docs/day3/` — Day 3 run sheet, findings, and dry-run script (`run_dryrun.py` reads `OKTA_API_TOKEN` from the environment)
- `CHANGELOG-v1.7.1.md` — latest changes; earlier changelogs are in this folder too
- `day06-bank-embedded/` — FirstBank white-label embedded IDX lab (trial org); live demo at `https://fb.eeworx.dev`. VPS deploy and rollback are in its README.

Keep real secrets out of Git. Use `*.env.example` files as templates, and put live values in ignored env files such as `okta-lab.env` or `https-lab/vps/trainer.env`.

These are reference starting points for the Participant Lab Guide (v1.6). Every file uses placeholders such as
`{yourOktaDomain}`. Keep real client secrets, API tokens and private keys out of these files and out of Git:
put them in environment variables (see `okta-lab.env` in Lab 0.3) and add that file to `.gitignore`.

**Shared training org:** the class works in one shared Okta org. Every object you create starts with your
prefix (`{px}-`, e.g. `jd-`), and you sign in through your own authorization server `{px}-as`. Set these
in `okta-lab.env`: `PX`, `OKTA_DOMAIN`, `AS_ID`, `AUDIENCE`. Scripts that create or read users take
`LAB_PREFIX=$PX` so you never touch another participant's objects.

**HTTPS lab URLs (v1.6):** every web app can run behind a public HTTPS name,
`https://{px}-<app>.okta-lab.eeworx.dev` (yours, through the class relay) or `https://<app>.okta-lab.eeworx.dev`
(the trainer's demo). Start the app with `APP_BASE_URL=<that URL>` and run `https-lab/participant/lab-tunnel.sh`
(needs `PX` and the class `FRP_TOKEN`). Without them everything still runs on `http://localhost:<port>` as before.
See `https-lab/README.md` (scheme, local mkcert fallback) and `https-lab/TRAINER-SETUP.md` (one-time VPS and DNS).

| Path | Lab | Run with |
|---|---|---|
| `tools/pkce.sh` | 5.2, 7.1 | `source tools/pkce.sh` (exports CODE_VERIFIER, CODE_CHALLENGE, STATE, NONCE, AUTHORIZE_URL) |
| `tools/jwt-decode.sh` | 5.x-8.x | `tools/jwt-decode.sh "$ACCESS_TOKEN"` (decodes locally; never paste tokens into websites) |
| `tools/simulate-okta-hooks.sh` | 6.2, 6.3 | Offline fallback when no tunnel is allowed: `HOOK_SECRET=... tools/simulate-okta-hooks.sh events` or `... token`; `HOOK_URL=https://...` tests through the public name |
| `https-lab/` | all web labs, trainer | `participant/lab-tunnel.sh` (participants), `vps/` Docker Compose with Caddy + frp + demo apps (trainer), `local/https-local.sh` (mkcert), `cloudflared/` (alternative) |
| `tools/cleanup-shared-org.mjs` | trainer | `node tools/cleanup-shared-org.mjs --prefix jd` (dry run) then `--apply`; see the header for token scopes |
| `day01-saml-sp/` | 1.1, 1.4 | `npm install && APP_BASE_URL=https://$PX-saml.okta-lab.eeworx.dev OKTA_SAML_METADATA_URL=... node server.mjs` → :8084 (ACS `/saml/acs`, entity ID `/saml/metadata`) |
| `day01-saml-sp-spring/` | 1.1, 1.4 (optional Java SP) | `APP_BASE_URL=https://$PX-saml.okta-lab.eeworx.dev OKTA_SAML_METADATA_URL=... mvn spring-boot:run` → :8084, same ACS and entity ID as the Node SP. See its README. To serve it as the trainer demo: append `docker-compose.saml-spring.yml` to `COMPOSE_FILE` |
| `day01-spring-web-login/` | 1.2 | `OKTA_ISSUER=$OKTA_DOMAIN/oauth2/$AS_ID OKTA_CLIENT_ID=... OKTA_CLIENT_SECRET=... APP_BASE_URL=https://$PX-oidc.okta-lab.eeworx.dev mvn spring-boot:run` → :8080 (without APP_BASE_URL: http://localhost:8080) |
| `day03-policies/` | 3.1–3.4 | No new app: existing-users edition, Class Lab apps policy ids, and how to run `day01-spring-web-login` against `Class-Lab Web App` on localhost |
| `day02-cognito/` | 2.4 (optional) | AWS CLI scripts for the Cognito federation lab: `part-a-cognito-idp.sh`, `part-b-okta-as-idp.sh`, `cleanup.sh` (your own AWS account); trainer `okta-idp-trainer.sh`. See its README |
| `day04-oauth-service-app/get-token.mjs` | 4.1 | `npm install && node get-token.mjs` (env vars listed at the top of the file) |
| `day04-oauth-service-app/ServiceToken.java` | 4.1 | `java ServiceToken.java` (JDK 17+, no dependencies; key must be PKCS#8 PEM) |
| `day04-okta-api/` | 4.2–4.8 | Management API pack: Postman collection + environment (`npx newman run okta-day04.postman_collection.json -e okta-day04.postman_environment.json --env-var apiKey=...`), `node-sdk/` (`npm install && node list-users.mjs`), `java-sdk/` (`mvn -q compile exec:java -Dmain=lab.ListUsers`), `curl/okta-api-cheatsheet.sh <section>`. STAGED users only; see its README |
| `day05-resource-server/` | 5.4 | `OKTA_ISSUER=$OKTA_DOMAIN/oauth2/$AS_ID OKTA_AUDIENCE=$AUDIENCE mvn spring-boot:run` → :8081/api/orders (needs scope `orders:read`); public name `https://$PX-api.okta-lab.eeworx.dev` |
| `day06-system-log/logs.mjs` | 6.1 | `LAB_PREFIX=$PX node logs.mjs 'eventType eq "user.lifecycle.create"' 24` |
| `day06-event-hook/server.mjs` | 6.2 | `npm install && HOOK_SECRET=... LAB_PREFIX=$PX node server.mjs` → :8082/okta/events, public `https://$PX-event-hook.okta-lab.eeworx.dev/okta/events` via lab-tunnel.sh (fallback: ngrok, cloudflared) |
| `day06-token-hook/server.mjs` | 6.3 | `npm install && HOOK_SECRET=... node server.mjs` → :8083/okta/token, public `https://$PX-token-hook.okta-lab.eeworx.dev/okta/token` |
| `day06-bulk-provisioning/` | 6.4 | `LAB_PREFIX=$PX GROUP_ID=... node bulk-provision.mjs new-hires.csv` or `java BulkProvision.java new-hires.csv` |
| `day06-bank-embedded/` | Day 6 embedded IDX (FirstBank) | White-label lab on the trial org (`trial-9871328.okta.com`), not the shared class org. `cp .env.example .env`, fill in the client IDs/secret, `npm install && npm start` → :8080 and `/m`. Live trainer demo: `https://fb.eeworx.dev`. VPS deploy and rollback: see its README. |
| `mock-okta/mock-okta.mjs` | 6.4 | `node mock-okta.mjs` → http://localhost:9000 (offline practice: 429s, pagination, duplicates) |
| `day07-android-signin/` | 7.2, 7.3, 8.1, 8.3 | Android (Kotlin) lab app. `cp local.properties.example local.properties`, fill in issuer and clientId, then open in Android Studio or run `./gradlew assembleDebug` |

Requirements: Node.js 18+ (tested on 24), JDK 17+ and Maven 3.9+ for the Spring Boot projects
(Spring Boot 4.1.3, okta-spring-boot-starter 3.1.0). Android lab app: Android Studio with Android Gradle
Plugin 9.4 support, JDK 17+, Android SDK platform 37 (the Gradle 9.6.1 wrapper is included; Okta Mobile Kotlin
SDK BOM 3.2.0; Kotlin Gradle plugin 2.4.20). Common variables: `OKTA_DOMAIN=https://{yourOktaDomain}`
(no `-admin`), `OKTA_TOKEN`, and `OKTA_AUTH_SCHEME=Bearer` (default) or `SSWS` for a test API token.

Practise against the mock first, e.g. `OKTA_DOMAIN=http://localhost:9000 OKTA_TOKEN=test GROUP_ID=00gSALES LAB_PREFIX=jd node day06-bulk-provisioning/bulk-provision.mjs day06-bulk-provisioning/new-hires.csv`.

Test status: checked on 23 Nov 2026 against local mocks, then dry-run against the live shared org through the
APIs (Spring Boot apps, token scripts, bulk provisioning, System Log script, clean-up tool; see "Live dry run
results" in the Trainer Solutions Guide). The hook services were tested only with tools/simulate-okta-hooks.sh, and
the Android app was compiled (`./gradlew assembleDebug`) but not run on a device or against a live org.
Run everything in the shared org with a test participant account before class.
v1.6 (HTTPS): on Nov 24, 2026 the https-lab stack (Caddy with its internal CA, frps, the five apps in Docker) and
the new SAML SP were tested on a box without public DNS against local mock IdPs: TLS on every name, https
ACS/redirect values, signed SP- and IdP-initiated SAML responses, API 200/403/401, hooks through https, and a
simulated participant tunnel. Not tested: Let's Encrypt/DNS-01 issuance, real DNS, Okta on the new URLs.
v1.4 (optional Lab 2.4): the day02-cognito scripts and the clean-up tool's IdP and routing-rule handling were run
live on Nov 23, 2026 against a real AWS account (Cognito, ap-south-1) and the shared org; both parts passed end to
end (see day02-cognito/README.md). What a participant role may save still needs the rehearsal.
