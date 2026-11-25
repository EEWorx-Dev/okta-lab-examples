# Okta lab pack v1.6 (24 Nov 2026): HTTPS lab hostnames under okta-lab.eeworx.dev

v1.5 sources are backed up in `_work/src_backup_v1.5/`. The v1.5 guides, changelog and lab-code.zip are in `_work/v1.5-docs/` and `_work/lab-code-v1.5.zip`.
Participant guide: 55 pages. Trainer guide: 59 pages (was 55). The slide deck is unchanged.

## Hostname scheme
- Zone: `LAB_DOMAIN`, default `okta-lab.eeworx.dev`. You can change it in `vps/.env`, in `lab-tunnel.sh` (env var) and in `smoke-test.sh`.
- Participants: `https://{px}-<app>.okta-lab.eeworx.dev`, for example `https://jd-saml.okta-lab.eeworx.dev`. These names run on the participant's laptop and reach it through the class relay (frp).
- Trainer: `https://<app>.okta-lab.eeworx.dev`. These names run on the VPS.
- App names and local ports:
  - `saml` 8084
  - `oidc` 8080
  - `api` 8081
  - `event-hook` 8082
  - `token-hook` 8083
- Relay endpoint: `frp.okta-lab.eeworx.dev`. Because of this, `PX=frp` is reserved.
- Certificates: Caddy gets one Let's Encrypt wildcard `*.okta-lab.eeworx.dev` (plus the apex) through DNS-01. The zone can sit at any depth, because Let's Encrypt has no depth limit.
- Cloudflare free Universal SSL covers only `eeworx.dev` and `*.eeworx.dev`. If the zone is proxied or tunnelled through Cloudflare, the nested `*.okta-lab.eeworx.dev` needs its own wildcard edge certificate (Advanced Certificate Manager, paid). The other option is `LAB_DOMAIN=eeworx.dev`, which gives names like `jd-saml.eeworx.dev`.

## Lab code (lab-code.zip)
- New `day01-saml-sp/`: a real Node SAML SP for Lab 1.1, using @node-saml/node-saml 5.2.0.
  - ACS: `$APP_BASE_URL/saml/acs`.
  - Entity ID: `$APP_BASE_URL/saml/metadata`.
  - Supports SP-initiated and IdP-initiated sign-in, and SLO.
  - The home page shows the values to enter in Okta, plus the user's attributes and assertion.
- All web apps now honour X-Forwarded-Proto/Host and `APP_BASE_URL`. They have `/healthz`, a Dockerfile and optional native TLS (`TLS_CERT_FILE`/`TLS_KEY_FILE` for Node, `SERVER_SSL_*` for Spring).
  - Spring OIDC client: a BaseUrlFilter pins the redirect URI, post-logout URI and Location headers to `APP_BASE_URL`.
  - Resource server: `PORT`, `CORS_ALLOWED_ORIGINS`.
- New `https-lab/`:
  - `vps/`: Docker Compose with Caddy (googleclouddns/cloudflare DNS-01, or an internal CA for tests), frps 0.72.0 and the trainer apps. Includes `smoke-test.sh`.
  - `participant/lab-tunnel.sh`: downloads and checks frpc, connects over wss:443 with certificate verification, and prints the Okta values (`--urls`).
  - `local/https-local.sh`: mkcert localhost fallback.
  - `cloudflared/`: an untested Cloudflare Tunnel alternative.
  - `TRAINER-SETUP.md`: the one-time setup.
- `tools/simulate-okta-hooks.sh` accepts a `HOOK_URL` override, so it can test the public https names.

## Guides
- Participant guide:
  - New conventions row for the public URLs.
  - New tunnel steps in Lab 0.2.
  - Lab 1.1 is rewritten around the new SP.
  - Labs 1.2, 1.3, 1.4, 3.x, 5.4, 6.2 and 6.3 use the https names, with ngrok and localhost kept as fallbacks.
- Trainer guide:
  - New section "HTTPS lab hostnames: one-time infrastructure (v1.6)".
  - Revised hook-tunnel ladder (lab relay first).
  - Updated version history, dry-run checklist and solutions.

## Not verified
- Real Okta end to end.
- Let's Encrypt issuance against real DNS.
- Windows and macOS runs of lab-tunnel.sh.
- 20 or more concurrent tunnels.
- Signed SLO.
- Spring post-logout redirect against Okta.
- Cloudflare Tunnel.

See `_work/https-test/RESULTS.md` for what was tested on the box.

## Addendum (25 Nov 2026): deployed on mgw-server (45.132.240.241)
- New creds-free TLS mode `Caddyfile.http01`: per-host Let's Encrypt certificates issued on demand, with an
  ask-endpoint allowlist. `ACME_CHALLENGE=http|alpn`, `ACME_CA`.
- New `docker-compose.traefik.yml`: label-only SNI passthrough behind an existing Traefik.
- New `docker-compose.public.yml`: port publishing for a standalone VPS. The base compose file no longer publishes
  ports.
- New alternative B: `Caddyfile.traefik-tls` plus `traefik-labels.sh`.
- Compose files are now plain YAML (no anchors or `!reset`), for Hostinger Docker Manager.
- Fixed: Node app healthchecks (`CMD-SHELL`, so `${PORT}` expands).
- `oidc-client` and `orders-api` moved to compose profile `okta`.
- Smoke test: SKIP for apps that aren't started, and `UNCONNECTED_PX`.
- Shared Caddy routes are now in `routes.caddy`, with a 503 page for apps that aren't running.
- The guides (docx/pdf) were not regenerated for this addendum. `TRAINER-SETUP.md` section 5b has the details.

## Addendum (25 Nov 2026): Spring Boot SAML SP example
- New `lab-code/day01-saml-sp-spring/`: a Spring Boot 4.1.3 / Spring Security 7 SAML 2.0 SP (OpenSAML 5, Maven)
  that presents the same public contract as `day01-saml-sp` (ACS `/saml/acs`, entity ID `/saml/metadata`, port 8084,
  `/healthz`, `APP_BASE_URL` and forwarded-header support).
- Optional trainer swap: `https-lab/vps/docker-compose.saml-spring.yml`. The default compose file still builds the
  Node SP; append the overlay to `COMPOSE_FILE` to serve the Spring app at `saml.$LAB_DOMAIN`.
- SP-initiated login and metadata were tested on the box against `testdata/idp-metadata.xml` (`/healthz` 200,
  metadata ACS is https when `APP_BASE_URL` is set, `/saml/login` issues a signed-redirect AuthnRequest). Not
  verified: a real Okta sign-in (SP- or IdP-initiated) or SAML Single Logout.


## Addendum (25 Nov 2026, evening IST): Day 3 existing-users edition
- The shared org is at its active-user cap. Day 3 labs 3.1–3.4 no longer create or activate users (no Sam or Erin accounts). The participant is the Sales test user in `{px}-Sales`. Lockout is own-account only; suspend is a trainer demo; Workflows is a trainer demo unless the role is assigned; Okta Verify push stays off (cancel the challenge, or watch the demo).
- Shared starting policy `Class Lab apps` (password, 1 factor) and practice app `Class-Lab Web App` (localhost:8080) were created in the org. Trainer OIDC, SAML and Lab Orders apps were left on Any two factors.
- Sources: `_src/c_day1_3.py`, `_src/s_all.py`, `_src/s_delivery.py` (Day 3 flex), `lab-code/day03-policies/README.md`. Guides regenerated from these sources. See `/workspace/okta-labs/day3-dryrun/Day3-run-sheet.md`.
