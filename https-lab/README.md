# HTTPS lab hostnames (lab pack v1.6)

Every web app in the lab pack gets a public HTTPS name under `okta-lab.eeworx.dev`, so Okta can use real
https URLs: the SAML ACS URL, OIDC redirect URIs and hook URLs.

## Hostname scheme

| App (folder) | Local port | Participant (their laptop) | Trainer demo (VPS) | Okta values |
|---|---|---|---|---|
| SAML SP (`day01-saml-sp`, or `day01-saml-sp-spring`) | 8084 | `https://{px}-saml.okta-lab.eeworx.dev` | `https://saml.okta-lab.eeworx.dev` | ACS `…/saml/acs`, Audience (SP Entity ID) `…/saml/metadata`, optional SLO `…/saml/slo` |
| OIDC web app (`day01-spring-web-login`) | 8080 | `https://{px}-oidc.okta-lab.eeworx.dev` | `https://oidc.okta-lab.eeworx.dev` | Sign-in redirect `…/login/oauth2/code/okta`, Sign-out redirect `…` (base URL) |
| Orders API (`day05-resource-server`) | 8081 | `https://{px}-api.okta-lab.eeworx.dev` | `https://api.okta-lab.eeworx.dev` | `…/api/orders` (CORS via `CORS_ALLOWED_ORIGINS`) |
| Event hook (`day06-event-hook`) | 8082 | `https://{px}-event-hook.okta-lab.eeworx.dev` | `https://event-hook.okta-lab.eeworx.dev` | Hook URL `…/okta/events` |
| Token hook (`day06-token-hook`) | 8083 | `https://{px}-token-hook.okta-lab.eeworx.dev` | `https://token-hook.okta-lab.eeworx.dev` | Hook URL `…/okta/token` |

`{px}` is the participant prefix without the dash (e.g. `jd` → `jd-saml.okta-lab.eeworx.dev`).

`day01-saml-sp-spring/` is an optional Spring Boot SAML SP with the same ACS, entity ID, port and hostnames.
Participants run it instead of the Node app on 8084. To serve it as the trainer demo, append
`vps/docker-compose.saml-spring.yml` to `COMPOSE_FILE` (the default stack stays on the Node SP). See its README.

Why it looks like this:

- **One zone, one label per name** (`jd-api.okta-lab.eeworx.dev`, not `api.jd.okta-lab…`): a single wildcard
  certificate `*.okta-lab.eeworx.dev` and a single wildcard DNS record cover the trainer and every participant.
  The zone is configurable (`LAB_DOMAIN`, default `okta-lab.eeworx.dev`).
- **Certificate depth:** Let's Encrypt (the default, via Caddy) issues `*.okta-lab.eeworx.dev` with no extra
  cost. Behind Cloudflare's proxy/Tunnel, free Universal SSL covers only `*.eeworx.dev`, so these two-level
  names need Advanced Certificate Manager. The alternative is `LAB_DOMAIN=eeworx.dev`. See TRAINER-SETUP.md step 0.
- **A hostname per participant per app**, not paths or ports: each participant has their own exact ACS URL,
  redirect URIs and hook URLs, the apps need no path prefixes, and nobody collides in the shared org.
- **Stable URLs**: unlike free ngrok URLs, they stay the same all week, so hooks can be registered before class
  and survive a laptop restart.
- **Relay on your own VPS** (frp behind the same Caddy): laptops need only outbound HTTPS (443); no ngrok or
  Cloudflare accounts for participants.

There's no SPA in the lab pack. If you add one, give it a name such as `{px}-spa.okta-lab.eeworx.dev`, add it to
Okta's Trusted Origins (CORS) only if it calls Okta APIs from the browser, and put it in the API's `CORS_ALLOWED_ORIGINS`.

## How the apps build https URLs

- `APP_BASE_URL` (e.g. `https://jd-saml.okta-lab.eeworx.dev`) is the public base URL. The SAML SP
  derives ACS, entity ID and SLO from it; the Spring web app pins redirect_uri, post-logout redirect and its own
  redirects to it; the hook services print the URL to register.
- Without `APP_BASE_URL`, every app trusts `X-Forwarded-Proto` / `X-Forwarded-Host` from the proxy
  (Express `trust proxy`, Spring `server.forward-headers-strategy=framework`). Caddy sets them; the participant
  tunnel adds `X-Forwarded-Proto: https` because frps doesn't pass Caddy's on.
- With neither, nothing changes from v1.5: `http://localhost:<port>`.
- Every app has `GET /healthz` and can serve HTTPS itself (`TLS_CERT_FILE`/`TLS_KEY_FILE` for Node,
  `SERVER_SSL_CERTIFICATE`/`SERVER_SSL_CERTIFICATE_PRIVATE_KEY` for Spring).

## Three ways to run it

1. **Default: VPS + Caddy + frp relay** (`vps/`). One-time trainer setup: [TRAINER-SETUP.md](TRAINER-SETUP.md).
   - Caddy terminates TLS for `*.okta-lab.eeworx.dev` with a Let's Encrypt wildcard (DNS-01: Google Cloud DNS or Cloudflare).
   - `<app>` names go to the trainer containers on the VPS.
   - `frp.okta-lab.eeworx.dev` is the participants' tunnel endpoint (WebSocket over 443).
   - Every other name goes to frps, which hands it to the laptop that registered it.
   - Participants run `participant/lab-tunnel.sh` with `PX` and `FRP_TOKEN`.
2. **Local HTTPS, no tunnel** (`local/https-local.sh`): a mkcert certificate for `localhost`. Okta accepts
   `https://localhost:8084/saml/acs` and `https://localhost:8080/...` redirect URIs because the browser calls
   them. Hooks can't work this way (Okta must reach the service), so use the offline simulator for those.
3. **Cloudflare Tunnel** (`cloudflared/`, not tested): needs eeworx.dev on Cloudflare, and either Advanced
   Certificate Manager for `*.okta-lab.eeworx.dev` or `LAB_DOMAIN=eeworx.dev`. See `cloudflared/README.md`.

## Participant quick start

```bash
export PX=jd FRP_TOKEN='…from the trainer…'
lab-code/https-lab/participant/lab-tunnel.sh --urls      # your URLs and the values for Okta
lab-code/https-lab/participant/lab-tunnel.sh             # all five apps (or: saml oidc | events token | api)

# in another terminal, e.g. the SAML SP:
cd lab-code/day01-saml-sp && npm install
export APP_BASE_URL=https://$PX-saml.okta-lab.eeworx.dev
export OKTA_SAML_METADATA_URL='https://{yourOktaDomain}/app/{appId}/sso/saml/metadata'
node server.mjs
```

`lab-tunnel.sh` works on macOS (bash 3.2), Linux and Git Bash on Windows. It downloads frpc 0.72.0 to
`~/.okta-lab/bin` with a pinned SHA-256. The token stays in the environment, not in the generated config, and
it checks the relay's certificate against the system CA bundle (`FRP_CA_FILE` overrides it, e.g. behind a
TLS-inspecting proxy). Other options: `FRP_SERVER`, `FRP_PORT`/`FRP_PROTOCOL` (direct mode: `7000`/`tcp`),
`LAB_DOMAIN`, `OKTA_LAB_HOME`.

## Files

```
https-lab/
  README.md, TRAINER-SETUP.md
  vps/docker-compose.yml        caddy + frps + the five trainer apps (built from ../../day*)
  vps/docker-compose.saml-spring.yml  optional: build saml-sp from day01-saml-sp-spring instead of the Node SP
  vps/Caddyfile                 host routing; TLS snippet chosen by LAB_TLS_MODE (tls/gcloud|cloudflare|internal.caddy)
  vps/caddy/Dockerfile          Caddy 2.11 + caddy-dns/googleclouddns + caddy-dns/cloudflare
  vps/frps/                     frp 0.72.0 server (checksum-pinned), frps.toml, "not connected" page
  vps/.env.example, trainer.env.example, smoke-test.sh
  participant/lab-tunnel.sh     participant tunnel (frpc over wss)
  local/https-local.sh          mkcert fallback
  cloudflared/                  Cloudflare Tunnel alternative (untested)
```
