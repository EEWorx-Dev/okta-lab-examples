# FirstBank Internet Banking — Day 6 embedded lab

White-label banking lab for `https://trial-9871328.okta.com`. The web (and mobile-preview) app collects everything on FirstBank screens and talks to Okta with the Identity Engine Interaction Code flow. Users are never redirected to an Okta-hosted page.

Phase 1 lives here: a server-side Node/Express app using `@okta/okta-auth-js` (IDX). Tokens come from a **dedicated** custom authorization server, **FirstBank Banking** (`aus1aehya49Kl46Yo698`, audience `api://firstbank`), not from the class Orders server. There are two OIDC clients: **FirstBank Internet Banking** (confidential web) and **FirstBank Mobile** (public native, used by `/m`). The class trainer app, Class-Lab Web App, default authorization server, and Orders policy rules were left unchanged.

## Customer journey

Users are **pre-provisioned as STAGED** customers. Register means **activation**, not self-service profile enrollment.

1. The branch (or this lab) already created the customer in Okta, in the **FirstBank Customers** group.
2. On **Activate my ID**, the customer enters a customer ID (`CUST100001`) and date of birth. The bank checks a local core-banking CIF (`data/cif.json`), not an Okta-hosted sign-up form.
3. If the record matches and the Okta user is STAGED, the bank calls `POST /api/v1/users/{id}/lifecycle/activate?sendEmail=false`, keeps the activation token off the email path, and starts IDX with that token.
4. The customer sets a password on a FirstBank page.
5. The app offers **passkey** enrollment, then requires a **Google Authenticator** (TOTP) code as the additional factor.
6. Later sign-ins: customer ID → password → authenticator app (and passkey if it could be enrolled).
7. The accounts dashboard shows lab balances. The access token must have audience `api://firstbank` from the FirstBank Banking authorization server. `GET /api/accounts` enforces the same check.

### Customer IDs in this lab

This org rejects non-email usernames (`Username must be in the form of an email address`). The customer-facing ID is still `CUST100001`. The Okta login is `CUST100001@okta-lab.eeworx.dev`. The app maps one to the other via the CIF.

| Customer ID | Name | Date of birth | Okta login | Status when created |
|---|---|---|---|---|
| CUST100001 | Asha Raman | 1988-03-14 | CUST100001@okta-lab.eeworx.dev | **ACTIVE** (activated for class) |
| CUST100002 | Rohan Iyer | 1992-07-22 | CUST100002@okta-lab.eeworx.dev | STAGED |
| CUST100003 | Meera Shah | 1985-11-05 | CUST100003@okta-lab.eeworx.dev | STAGED |

CUST100001 was activated after Elisha approved using Akshaya Bombay's licensed slot. Akshaya (`00u1aa3uuxdvlff2T698`) was **deactivated, not deleted**, and her user object was backed up under `/workspace/okta-labs/banking-lab/backup/`. Leave Asha ACTIVE for class. Lab password and TOTP seed are only in gitignored `data/lab-credentials.txt` (chmod 600) — do not print that file.

To re-test sign-in without re-activating: `python3 scripts/e2e-activate.py --login-only`. The harness waits for the next 30-second TOTP window and never reuses a code (Okta rejects a TOTP that was already used in the same window — for example right after enrollment).

## Run it

```bash
cd day06-bank-embedded
# .env already holds the new app's client secret (chmod 600, not committed)
# Activate / status checks call the Users API as a machine identity (see "User identity vs machine identity"):
export OKTA_SERVICE_CLIENT_ID=0oa1aokft65zCrRRF698
export OKTA_SERVICE_PRIVATE_KEY_FILE=/path/to/firstbank-activation-key.pem   # or OKTA_SERVICE_PRIVATE_KEY="<PEM>"
# Fallback only if the two service variables are missing: export OKTA_API_TOKEN=...  (full admin rights, avoid)
npm start
# http://localhost:8080
# http://localhost:8080/m   — mobile banking preview
```

`npm run smoke` checks CIF, `/v1/interact`, IDX introspect/identify and the Users API list. It does not print secrets. The activation preview is skipped unless `SMOKE_ALLOW_ACTIVATE=1`, because it can really activate a user when a slot is free.

## User identity vs machine identity

The bank uses two Okta apps for two different jobs.

| | **FirstBank Internet Banking** (web app) | **FirstBank Activation Service** (API Services app) |
| --- | --- | --- |
| Identity type | User identity: *who is this customer?* | Machine identity: *the bank's back office* |
| Client ID | `0oa1aehwumaTjDtTk698` | `0oa1aokft65zCrRRF698` |
| Grant | Authorization code with PKCE / Interaction Code (customer signs in with password + OTP) | `client_credentials` with `private_key_jwt` (no user, no secret, no browser) |
| Gets | ID + access token for that customer (`cust_id`, `accounts:*` scopes) on the Banking auth server | Org access token with `okta.users.read` and `okta.users.manage`, valid 1 hour |
| Can do | Only what that customer may do (`/accounts`, `/payments`) | Read FirstBank Customers and activate a STAGED one after the CIF check. Nothing else |
| Authority comes from | The customer's identity and consent | A **custom admin role** bound to the app, limited to a **resource set** |

Why both: the customer must never hold admin power, and the bank must not borrow a human admin's. The old setup used a Super Admin SSWS API token for activation, which could change policies and admins. The service app replaces it with the minimum needed (least privilege), signs each request with a private key (no shared secret in env), and its token expires after an hour.

### What the service app is allowed to do

- OAuth scopes (grants): `okta.users.read`, `okta.users.manage`. The scopes only set the ceiling.
- Custom admin role **FirstBank Activation** (`cr01aokezbv6rQqPk698`) with exactly two permissions: `okta.users.read`, `okta.users.lifecycle.activate`.
- Resource set **FirstBank Customers** (`iam1aokg2xocVZObz698`) containing only `orn:okta:directory:<orgId>:groups:00g1aehvpygPUserG698:contained_resources`, which is every user in the FirstBank Customers group (including future members), and not the group object itself.
- Role binding `irb1aokhxpcsim9jG698` ties the role + resource set to the app.
- Result: reading any other user, or calling an admin API (apps, groups, policies, roles), returns 403. Deactivate and delete are refused even for group members.

### Setup steps (already done in this org)

1. Admin Console, **Applications, Create App Integration, API Services**, name `FirstBank Activation Service`. Under **General, Client Credentials** choose **Public key / Private key**, add a key. Turn **Require Demonstrating Proof of Possession (DPoP)** off (the app code does not implement DPoP).
2. Generate the key pair: `openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out firstbank-activation-key.pem; chmod 600 firstbank-activation-key.pem`. Register the public key as a JWK with `kid` `firstbank-activation-1` (the code uses that `kid`; override with `OKTA_SERVICE_KEY_ID`).
3. **Okta API Scopes**: grant `okta.users.read` and `okta.users.manage` only.
4. **Security, Administrators, Roles**: create custom role `FirstBank Activation` with the two permissions above. **Resources**: create resource set `FirstBank Customers` with the group-users resource. **Admin roles** tab of the app: assign the role with that resource set. (API: `POST /api/v1/iam/roles`, `POST /api/v1/iam/resource-sets`, `POST /oauth2/v1/clients/{clientId}/roles`.)
5. Deploy: set `OKTA_SERVICE_CLIENT_ID` and `OKTA_SERVICE_PRIVATE_KEY_FILE` (or `OKTA_SERVICE_PRIVATE_KEY`) in the container environment, remove `OKTA_API_TOKEN`, then revoke the old SSWS token.

`src/okta-admin.js` logs `auth mode: service` (or `ssws` when it falls back) at startup. It caches the access token until a minute before expiry. Keys and tokens are never logged.

**Trial cap guard.** In service mode the app can only see the FirstBank Customers group, so it cannot count org-wide licensed users. The pre-check is skipped and Okta's own refusal (HTTP 400/403/409) is shown to the customer with the "no free slot" banner. The org-wide pre-check still runs in `ssws` fallback mode.

## What was configured in the org

Created objects (IDs were recorded in a local, gitignored `data/created-ids.json`; keep your own copy for `scripts/rollback.sh`):

- Group **FirstBank Customers** `00g1aehvpygPUserG698`
- OIDC app **FirstBank Internet Banking** `0oa1aehwumaTjDtTk698` (authorization_code, refresh_token, interaction_code; PKCE required; client secret in `.env`)
- OIDC native app **FirstBank Mobile** `0oa1aehzvsvMstt56698` (PKCE, no secret, authorization_code, refresh_token, interaction_code). Used by the `/m` preview. Assigned to the same FirstBank Customers group and the same app sign-in policy.
- Custom authorization server **FirstBank Banking** `aus1aehya49Kl46Yo698`, audience `api://firstbank`, scopes `accounts:read`, `accounts:write`, `payments:create`. Access policy `00p1aei1pho01hqV7698` allows only the two FirstBank apps. Rule `0pr1aei50z8SbUFkM698` allows `authorization_code` + `interaction_code` (refresh tokens use `offline_access`). Claims: `cust_id` (login prefix before `@`, access and ID token) and `permissions` (access token). The first `permissions` expression (`Arrays.flatten(user.getGroups(...).![profile.permissions])`) failed Okta claim evaluation (`user_claim_evaluation_failure`), so it is now `isMemberOfGroupName("FirstBank Customers") ? Arrays.flatten("accounts:read", "accounts:write", "payments:create") : {}` — the same three values as the group profile, without projecting a custom group attribute.
- App sign-in policy **FirstBank Internet Banking** `rst1aehuxjvbeVLtV698` with rule `rul1aehtqar2RhGOj698` (password + possession, 2FA, re-auth 2 hours), mapped to **both** FirstBank apps
- Authenticator enrollment policy **FirstBank Customers enrollment** `00p1aehs7lrsHWBDm698` (priority 1, group-scoped): password required, Google Authenticator required, passkeys optional. Rule `0pr1aehubw89yJ8mu698`
- Three STAGED users listed above

The org-wide Default enrollment policy was **not** edited. Okta shifted its priority from 1 to 2 when the new group-scoped policy was inserted at priority 1. Its authenticator settings are unchanged.

### OTP choice

**Google Authenticator** (`google_otp`) is the OTP used here. It was already ACTIVE, supports self-enrollment in IDX, and can be shown as a QR/secret on a FirstBank page.

- **Custom OTP** was not added: enrollment is admin/Factors-API only, so a customer could not enroll it during activation.
- **Email OTP** is configured for recovery only and would show Okta-branded mail (templates are not editable on this trial).
- **Phone/SMS** is INACTIVE.

### Passkeys / WebAuthn

The Passkeys authenticator is ACTIVE (resident key and user verification required). Custom domain `login.fb.eeworx.dev` (id `OcD1aei8nrwCYkc1o698`) is **`COMPLETED`** with an Okta-managed Let's Encrypt cert (`CN=login.fb.eeworx.dev`, expires 28 Feb 2027, 12:51 AM IST). Both Okta edge IPs now serve that cert. The live VPS app at **https://fb.eeworx.dev** uses `OKTA_ORG_URL=https://login.fb.eeworx.dev` and `OKTA_ISSUER=https://login.fb.eeworx.dev/oauth2/aus1aehya49Kl46Yo698`. A local `.env` may still use the trial issuer for localhost work. The Passkeys RP ID is **`fb.eeworx.dev` and enabled**. A WebAuthn enroll challenge for Asha returned `rp.id=fb.eeworx.dev`. Elisha (`elisha.ebenezer@eeworx.dev`, iCloud Keychain) and Vishal (`Vishal.KumarSingh@firstcitizens.com`, Samsung Pass) must re-enroll; their old passkeys were bound to `trial-9871328.okta.com`. Redirect URIs and a Trusted Origin for `https://fb.eeworx.dev` are already on both FirstBank apps (localhost URIs kept). Passkey ceremonies only complete on `https://fb.eeworx.dev` (or another subdomain of that RP ID); localhost is rejected by the browser. A popup or iframe on the Okta domain would work technically and would break the “never see Okta” rule, so it is not used. See TRAINER-NOTES.md and the VPS section below.

Enrollment policy therefore marks passkeys **optional**, and the sign-in policy requires password + possession (which Google Authenticator can satisfy). The UI still walks through passkey enroll/verify and explains a failure honestly, with Skip when IDX allows it.

## Mobile banking

`http://localhost:8080/m` is a phone-framed preview of the same CIF and policies, but it uses the **FirstBank Mobile** native OIDC client (PKCE public client, no secret) against the FirstBank Banking server.

A production iOS/Android app would use this same client ID (or a store-specific sibling), the FirstBank Banking issuer, and the **Okta Identity SDK** (IDX / Interaction Code) so credentials never leave the bank UI. The **Devices SDK** (custom authenticator push) remains a stretch: this org has no `custom_app` and no APNs/FCM push providers. See `TRAINER-NOTES.md` for the class script, how to free a slot for a live activation (description only), and talking points.


## VPS deploy (`https://fb.eeworx.dev`)

The trainer demo is live at **https://fb.eeworx.dev** (Let's Encrypt, deployed 30 Nov 2026 around 1:05 PM IST). The Okta issuer is `https://login.fb.eeworx.dev`. DNS: `fb.eeworx.dev` A record → `45.132.240.241` (`server.mgw.eeworx.dev`). Do **not** restart or reconfigure `edge-traefik-1` or any MGW container. Traefik's Docker provider picks up a new HostSNI passthrough label when the Caddy container is recreated.

### Files in this repo

- `day06-bank-embedded/` — app and `Dockerfile` (listens on `APP_BIND`, default `127.0.0.1`; Docker sets `0.0.0.0`)
- `https-lab/vps/docker-compose.firstbank.yml` — `firstbank` service plus a Caddy volume and Traefik HostSNI(`fb.eeworx.dev`) passthrough label
- `https-lab/vps/firstbank.caddy` — site block: TLS on demand, reverse proxy to `firstbank:8080`
- `https-lab/vps/Caddyfile.http01` — allow `fb.eeworx.dev` in the on-demand TLS ask endpoint, and `import firstbank.caddy`

`docker-compose.firstbank.yml` uses `build: ../../day06-bank-embedded` and `env_file: firstbank.env`. That build path is correct when you run Compose from `https-lab/vps` in a checkout of this repository. If the live stack lives in `~/okta-lab` as a copy of only the `vps/` folder, either check out the repo so that relative path resolves, or change `build:` to the path where the app was copied and keep `firstbank.caddy` next to the Caddyfile.

### Deploy

1. Confirm DNS: `fb.eeworx.dev` A → the VPS. Do not create an A record on `login.fb` (that name stays a CNAME to Okta).
2. On the VPS, from `https-lab/vps` (or `~/okta-lab` if that directory is this folder), copy the files above if they are not already there.
3. Create `firstbank.env` (`chmod 600`, **never commit**; already covered by `*.env` in `.gitignore`) from `.env.example`, with at least:
   - `OKTA_ORG_URL=https://login.fb.eeworx.dev`
   - `OKTA_ISSUER=https://login.fb.eeworx.dev/oauth2/aus1aehya49Kl46Yo698`
   - `APP_BASE_URL=https://fb.eeworx.dev`
   - `OKTA_REDIRECT_URI=https://fb.eeworx.dev/callback`
   - `OKTA_MOBILE_REDIRECT_URI=https://fb.eeworx.dev/m/callback`
   - `APP_BIND=0.0.0.0`
   - the real client secret and a unique `SESSION_SECRET` (not the placeholders)
   - `OKTA_SERVICE_CLIENT_ID=0oa1aokft65zCrRRF698` and `OKTA_SERVICE_PRIVATE_KEY=<the PEM on one line with literal \n between lines>` (Compose `env_file` does not do multi-line values; the app converts the literal `\n`). Do not set `OKTA_API_TOKEN` any more.
4. Back up the stack `.env` (includes `COMPOSE_FILE`) and `Caddyfile.http01`.
5. Append `docker-compose.firstbank.yml` to `COMPOSE_FILE` in the stack `.env`.
6. `docker compose up -d --build firstbank caddy` — this may recreate Caddy so Traefik learns the new HostSNI label. Do not restart `edge-traefik-1`.
7. Confirm `https://fb.eeworx.dev` returns 200 with a valid Let's Encrypt certificate, and that existing trainer hosts still return 200 (`saml.okta-lab.eeworx.dev`, `oidc.okta-lab.eeworx.dev`, `spa.okta-lab.eeworx.dev`).

Local development stays `npm start` on `http://localhost:8080`. Passkeys will not complete there.

### Rollback (VPS only — does not delete Okta objects)

```bash
# While COMPOSE_FILE still includes docker-compose.firstbank.yml:
docker compose stop firstbank
docker compose rm -f firstbank

# Restore the pre-deploy stack .env (COMPOSE_FILE) and Caddyfile.http01 from the backups:
cp -a .env.bak-YYYYMMDDHHMMSS .env
cp -a Caddyfile.http01.bak-YYYYMMDDHHMMSS Caddyfile.http01

# Recreate Caddy so the HostSNI(`fb.eeworx.dev`) label is dropped.
# Do not restart or edit edge-traefik-1 or MGW.
docker compose up -d caddy

# Optional: remove firstbank.env and firstbank.caddy (unused once Caddyfile.http01 is restored)
```

To roll back the Okta objects themselves, keep a local `data/created-ids.json` and run `./scripts/rollback.sh` (see below). That script does not tear down the VPS container or DNS.

## Rollback

Removes **only** the FirstBank objects in a local `data/created-ids.json` (including the custom domain, if still listed). It will not delete the original ten users, the trainer app, Class-Lab Web App, or the Orders/default authorization servers. It will **not** delete Akshaya; reactivate her separately with `POST /api/v1/users/00u1aa3uuxdvlff2T698/lifecycle/activate?sendEmail=false` after a licensed slot is free.

```bash
export OKTA_API_TOKEN=...
./scripts/rollback.sh
```

## Existing users (do not delete unless Elisha asks)

The trial cap is 10 licensed users. Akshaya Bombay `Akshaya.B@firstcitizens.com` (`00u1aa3uuxdvlff2T698`) is **DEPROVISIONED** (deactivated with approval, not deleted) so CUST100001 could be activated. Do not delete her. Other existing users were not touched:

- DEPROVISIONED (restore, do not delete): Akshaya Bombay `Akshaya.B@firstcitizens.com`
- ACTIVE class participants (last login around 27 Nov 2026): Abhi, Parth, Akanksh, Shruti, Vishal, Shwetha, Govind (`@firstcitizens.com`)
- ACTIVE: Pooja Dhoot, Elisha Ebenezer (org admins — do not remove lightly)

## Security notes

- `.env`, activation tokens, and lab passwords are chmod 600 and gitignored. Do not print them.
- The Users API token is read from the process environment for Activate only; it is not stored in `.env` by default.
