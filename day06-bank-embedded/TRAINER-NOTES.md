# FirstBank lab — trainer notes

Use this as the class talking script. The org is `https://trial-9871328.okta.com` (custom login host `https://login.fb.eeworx.dev`). The live trainer demo is **https://fb.eeworx.dev** (VPS). Local work still runs at `http://localhost:8080` (phone preview at `/m`). Nothing in this note should be pasted into a slide that would reveal secrets; client secrets live in `.env` / `firstbank.env` only.

## The story you are selling

FirstBank already knows the customer. The branch (or a core-banking feed) pre-provisions a **STAGED** user in Okta. Internet Banking and Mobile Banking are FirstBank’s own screens. Okta is the engine behind the curtain. Nobody is redirected to an Okta-hosted page.

Customer ID is what the customer types (`CUST100001`). This trial org requires usernames to look like emails, so the Okta login is `CUST100001@okta-lab.eeworx.dev`. The app maps the two via a local CIF (`data/cif.json`). That is a realistic CIF-versus-UPN split, not a fudge you need to hide — explain it.

## Live journey (when one user slot is free)

1. Open **Activate my ID** (web or `/m`).
2. Enter `CUST100001` and date of birth `1988-03-14` (Asha Raman). The bank checks the CIF, then calls `POST /api/v1/users/{id}/lifecycle/activate?sendEmail=false`. FirstBank keeps the activation token; Okta does not email the customer.
3. She sets a password on a FirstBank page.
4. The app offers a **passkey** as the second factor, then requires a **Google Authenticator** code as the additional factor.
5. The accounts dashboard loads. Point at the token panel: **audience `api://firstbank`**, **cust_id `CUST100001`**, **permissions** from the FirstBank Customers group, issuer the **FirstBank Banking** authorization server — not the Orders server.
6. Repeat on `/m` and say this preview uses its **own native client** (`FirstBank Mobile`), same policy, same authorization server, PKCE public client. That is the shape of a real iOS/Android app.

Until a slot is free, you can still walk steps 1–2: a wrong DOB is rejected; a correct DOB stops with a clear cap message; STAGED customers stay STAGED. `npm run smoke` proves `/v1/interact`, introspect, and identify for both the web and mobile clients against the FirstBank server.

## Slot used for the live demo, and how to restore Akshaya

Elisha approved using Akshaya's slot. On 30 Nov 2026 around 1:23 AM IST her user object was backed up, then **deactivated** (not deleted).

- User: Akshaya Bombay, `Akshaya.B@firstcitizens.com`, id `00u1aa3uuxdvlff2T698`
- Previous status: PROVISIONED, `lastLogin` empty, groups Everyone + Contractors
- Current status: **DEPROVISIONED**
- Backup (chmod 600): `/workspace/okta-labs/banking-lab/backup/user-akshaya-bombay-00u1aa3uuxdvlff2T698.json`

**Reactivate her** (do not create a new user) when the demo no longer needs the slot, or if she needs access again:

```bash
# After deactivating or rolling back CUST100001, if you need the slot back for Akshaya:
curl -X POST \
  -H "Authorization: SSWS $OKTA_API_TOKEN" \
  -H "Accept: application/json" \
  "https://trial-9871328.okta.com/api/v1/users/00u1aa3uuxdvlff2T698/lifecycle/activate?sendEmail=false"
```

That should return her to **PROVISIONED** (she had never set a password or signed in). She was never in FirstBank Customers. Do not run this while CUST100001 is still ACTIVE unless a licensed slot is free — the trial cap is 10.

CUST100001 Asha Raman is **ACTIVE** and left that way for class. Lab sign-in values (password and TOTP seed) are only in the gitignored file `day06-bank-embedded/data/lab-credentials.txt` (chmod 600). Do not put them in slides.

After class you may deactivate only CUST100001 (`00u1aehwbkdekfzyX698`), then reactivate Akshaya. `./scripts/rollback.sh` removes FirstBank lab objects and the demo customers it created; it will **not** delete Akshaya. Reactivate her separately with the call above.

## User identity vs machine identity (say this out loud)

- **Web app = user identity.** FirstBank Internet Banking signs the customer in (password + OTP) and receives tokens that say which customer this is. It acts *as the customer* and can only do what that customer may.
- **Service app = machine identity.** FirstBank Activation Service (`0oa1aokft65zCrRRF698`) has no user. The server signs a JWT with its private key (`private_key_jwt`), gets a 1-hour org token with `okta.users.read` + `okta.users.manage`, and activates a STAGED customer after the CIF check. It acts *as the bank*.
- **Least privilege.** A custom admin role (`okta.users.read`, `okta.users.lifecycle.activate`) is bound to a resource set containing only the FirstBank Customers group. Scopes set the ceiling; the role and resource set set the real limit. Live proof: reading or activating a user outside the group returns 403, as does listing apps, groups or policies.
- **Why not an API token?** An SSWS token carries every right of the admin who made it (ours was Super Admin) and never expires. The service app is narrow, short-lived and keyless on the wire.
- Setup steps and the exact permissions are in README, "User identity vs machine identity". The private key lives only on the server (`OKTA_SERVICE_PRIVATE_KEY_FILE`); never put it in slides or git.
- Note: in service mode the "10 of 10 users" pre-check is skipped (the app can't see the whole org); Okta's refusal is shown instead.

## Passkey limitation (say this out loud)

The Passkeys authenticator is on, with resident keys and user verification required. The challenge’s **relying party ID is `fb.eeworx.dev`** (enabled after the custom domain was verified). A ceremony only completes on a page at `https://fb.eeworx.dev` (or another subdomain of that RP ID). `http://localhost:8080` is rejected by the browser. Related Origins (`https://fb.eeworx.dev/.well-known/webauthn`) would be needed only to allow extra origins such as localhost; we do not add it. A popup or iframe on the Okta domain would “work” and would break the white-label rule, so we do not do it.

That is why enrollment marks passkeys **optional**, and the sign-in policy is password + possession (Google Authenticator can satisfy it). The UI still offers passkey enroll/verify so students see a realistic screen and an honest error on localhost. For a real enroll/sign-in, use the live bank UI at **https://fb.eeworx.dev**.

## Authorization server talking points

- FirstBank does **not** share the class **Orders** server. It has its own custom authorization server, **FirstBank Banking** (`aus1aehya49Kl46Yo698`), audience **`api://firstbank`**.
- Scopes are bank verbs: `accounts:read`, `accounts:write`, `payments:create`, plus `openid` / `profile` / `offline_access`.
- The access policy is assigned **only** to FirstBank Internet Banking and FirstBank Mobile. A class SPA or the trainer app cannot get a token from this server.
- The rule allows `authorization_code` and `interaction_code`. Refresh tokens still work because both apps have the `refresh_token` grant and request `offline_access`. Okta does not accept `refresh_token` inside `grantTypes.include` on the rule (worth a quiz question).
- `cust_id` is an expression: `String.substringBefore(user.login, "@")`. `permissions` is an access-token claim (the name is reserved on ID tokens). Projecting `user.getGroups(...).![profile.permissions]` failed claim evaluation on this org, so the live expression is `isMemberOfGroupName("FirstBank Customers") ? Arrays.flatten("accounts:read", "accounts:write", "payments:create") : {}`. That matches the FirstBank Customers group profile (`accounts:read`, `accounts:write`, `payments:create`).

## MFA and OTP talking points

- Google Authenticator is the OTP: it was already active and supports **self-enrollment** in IDX, so the QR can appear on a FirstBank page.
- Custom OTP was deliberately not used: enrollment is admin/Factors-API only, so a customer could not enroll it during activation.
- Email is recovery-only on this org; phone is inactive. Email would also leak Okta branding because trial email templates cannot be edited.
- Okta rejects a TOTP that has already been used in the same 30-second window. If you enroll Asha and then immediately sign in again, wait for the next code. The e2e harness (`python3 scripts/e2e-activate.py --login-only`) does that automatically and will not retry the same code after a failure. Four rapid reuse failures previously produced “Too many attempts. Try again later.” Asha was not user-locked (`LOCKED_OUT`); it was a temporary authenticator rate limit.

## Mobile stretch (after this lab)

`/m` is a phone-framed preview of the same Node app, but it uses the **FirstBank Mobile** native OIDC client (PKCE, no secret, Interaction Code). A real build would:

1. Use the **Okta Identity SDK** (IDX / Interaction Code) in iOS or Android, with this client ID, the FirstBank Banking issuer, and a claimed redirect such as `com.firstbank.mobile:/callback`.
2. Collect customer ID, password, passkey, and TOTP in the bank’s own UI — same remediations the web app already handles.
3. Optionally, later, the **Devices SDK** to turn the bank app into a **custom authenticator** (push / number challenge) for web login. That needs a `custom_app` authenticator and APNs/FCM push providers, which this trial does not have yet. Treat it as a stretch, not day-6 homework.

## If something fails in class

- “Username must be an email” — they typed `CUST100001` into the Admin Console user form. Use the app, or create `CUST10000x@okta-lab.eeworx.dev`.
- Activate dies with a cap / license error — 10 licensed users are already taken. See the slot note above.
- Interact or “client not authorized” — confirm the issuer is `https://login.fb.eeworx.dev/oauth2/aus1aehya49Kl46Yo698` (or the trial issuer for a local `.env`), Interaction Code is still ticked under **Settings → Account → Embedded widget sign-in support**, and the app still has the `interaction_code` grant.
- Passkey prompt fails immediately — expected on localhost; use https://fb.eeworx.dev, or continue with the authenticator app.
- Dashboard “not issued for api://firstbank” — the access token came from the wrong authorization server (for example Orders). Sign in again through this app.

## Custom domain `login.fb.eeworx.dev` (COMPLETED)

Domain id `OcD1aei8nrwCYkc1o698`, brand `bnd1aei8nrrci5iM8698`, `certificateSourceType: OKTA_MANAGED`.

Public DoH (dns.google and cloudflare-dns.com) now shows the correct records in the `eeworx.dev` Google Cloud DNS zone:

- `_acme-challenge.login.fb.eeworx.dev` TXT = `gwG4FyAm4LCJPqDxC-XBU1DX9LDx_CyDTHh1Y01cDyM`
- `login.fb.eeworx.dev` CNAME = `trial-9871328.customdomains.okta.com` (resolves to Okta's custom-domain edge)

The doubled names (`*.eeworx.dev.eeworx.dev`) are gone. There is still no CAA on `eeworx.dev` or `fb.eeworx.dev` (Let's Encrypt is allowed). Skipping CAA on `login` remains correct.

`POST /api/v1/domains/OcD1aei8nrwCYkc1o698/verify` first failed quickly (`Timeout or error occurred in DNS setting verification`). A retry at **1:49:58 AM IST on 30 Nov 2026** returned **`validationStatus: COMPLETED`**. Okta has issued a managed certificate: subject `CN=login.fb.eeworx.dev`, expires **Sunday 28 Feb 2027, 12:51 AM IST** (`2027-02-27T19:21:24.000Z`).

Okta issued the managed Let's Encrypt cert (`CN=login.fb.eeworx.dev`, expires 28 Feb 2027, 12:51 AM IST). Shortly after issuance, only one Global Accelerator IP (`76.223.112.12`) served that cert (chain: YR2 → Root YR → ISRG Root X1); `13.248.245.245` still presented `CN=*.kerberos.okta.com`. Both IPs later served the Let's Encrypt cert. The production VPS app uses the custom-domain issuer:

```bash
OKTA_ORG_URL=https://login.fb.eeworx.dev
OKTA_ISSUER=https://login.fb.eeworx.dev/oauth2/aus1aehya49Kl46Yo698
```

A local `.env` can stay on `https://trial-9871328.okta.com` for localhost work (passkeys will not complete there). This box hijacks `login.fb.eeworx.dev` to `198.18.0.1`; use `openssl s_client -servername login.fb.eeworx.dev` with `--resolve` to the public IPs when checking the cert.

Redirect URIs and a Trusted Origin are already in place (localhost URIs kept):

- Web `0oa1aehwumaTjDtTk698`: `https://fb.eeworx.dev/callback`
- Mobile `0oa1aehzvsvMstt56698`: `https://fb.eeworx.dev/m/callback`
- Trusted Origin `tos1aeiqbxeqbxEHN698`: `https://fb.eeworx.dev` (CORS + REDIRECT)

### Passkey RP ID — live: `fb.eeworx.dev`

Elisha approved the org-wide change. After the `_oktaverification.fb` TXT was published, `POST .../verify-rp-id-domain` returned **204** and `validationStatus=VERIFIED` at **2:08:52 AM IST on 30 Nov 2026**. `PUT` then set `settings.rpId.enabled=true`. GET confirms `domain.name=fb.eeworx.dev`. A WebAuthn enroll challenge for Asha (Factors API, pending factor then deleted so she has no stored passkey) returned **`activation.rp.id=fb.eeworx.dev`**.

**Elisha** (`elisha.ebenezer@eeworx.dev`, iCloud Keychain) and **Vishal** (`Vishal.KumarSingh@firstcitizens.com`, Samsung Pass) must **re-enroll** their passkeys. Those credentials were bound to `trial-9871328.okta.com` and will no longer work for Okta-hosted or Admin Console sign-in.

The method was backed up at `/workspace/okta-labs/banking-lab/backup/webauthn-method-aut19xaa35dJ3QBEW698-before-rpid.json`. Rollback restores that backup (no custom RP ID) before deleting the custom domain; that would not resurrect the old passkeys.

### Serving the bank app at `https://fb.eeworx.dev`

`login.fb.eeworx.dev` is the **Okta** host. The bank UI is **https://fb.eeworx.dev** so the WebAuthn origin is a subdomain of the RP ID. Do not put the app on the Okta custom domain, and do not restart or reconfigure `edge-traefik-1` or the MGW/edge proxy.

The trainer demo is deployed on the VPS (`server.mgw.eeworx.dev`, A record `fb.eeworx.dev` → `45.132.240.241`) with Docker + Caddy in the existing okta-lab stack. Deploy steps, `COMPOSE_FILE` changes, and VPS rollback commands are in `README.md`. The production env uses the custom-domain issuer and `APP_BASE_URL=https://fb.eeworx.dev`.

A tunnel (Cloudflare Tunnel, ngrok reserved hostname, or SSH/Caddy) to a local `:8080` is only needed if you are serving a development build on that hostname instead of the VPS. Do not create an A record on `login.fb`. localhost will still fail the passkey ceremony unless Related Origins lists it at `https://fb.eeworx.dev/.well-known/webauthn`.

### Manual passkey test (needs a browser and an authenticator)

The RP ID is already `fb.eeworx.dev`. localhost will fail the ceremony. Do this on the live VPS app:

1. Open **`https://fb.eeworx.dev/login`** — HTTPS, not `localhost`, not `login.fb.eeworx.dev` (that host is Okta, not the bank UI).
2. Sign in as **CUST100001** (Asha Raman) with password and Google Authenticator. Lab values are only in `data/lab-credentials.txt` (chmod 600); do not put them in slides.
3. When the app offers a passkey, enroll with Touch ID / Face ID / a security key. The browser challenge **rpId must be `fb.eeworx.dev`**.
4. Sign out, sign in again, and choose the passkey (the authenticator app can still satisfy possession if needed). The accounts dashboard should load. `GET /api/accounts` should show `aud=api://firstbank` and `cust_id=CUST100001`.
5. Related Origins (`https://fb.eeworx.dev/.well-known/webauthn`) is only needed for extra origins such as localhost. An app already at `https://fb.eeworx.dev` does not need it.

Elisha and Vishal should re-enroll their own passkeys in the Okta Admin Console (or any other app that uses this org's Passkeys authenticator), not necessarily in FirstBank.
