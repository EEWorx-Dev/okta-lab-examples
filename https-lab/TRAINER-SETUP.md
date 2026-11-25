# Trainer setup: HTTPS lab hostnames (one time, about 1 hour)

Result: `https://<app>.okta-lab.eeworx.dev` runs your demo apps, and every participant's laptop apps appear at
`https://{px}-<app>.okta-lab.eeworx.dev`. Do this at least a week before Day 0, then run the dry run from a
classroom laptop on the training network.

You need: the eeworx.dev DNS console, a small Linux VPS with a public IPv4, and about 30 minutes for DNS to settle.

## 0. The lab zone (LAB_DOMAIN)

All lab names live in one zone, `LAB_DOMAIN` (default `okta-lab.eeworx.dev`, set in `vps/.env` and, for
participants, `LAB_DOMAIN` before `lab-tunnel.sh`):

- Trainer: `saml`, `oidc`, `api`, `event-hook`, `token-hook` + `.okta-lab.eeworx.dev`
- Participants: `{px}-saml.okta-lab.eeworx.dev`, `{px}-oidc…`, `{px}-api…`, `{px}-event-hook…`, `{px}-token-hook…`
- Relay endpoint: `frp.okta-lab.eeworx.dev` (so no participant prefix may be `frp`)

Every name is exactly one label below `LAB_DOMAIN`, so **one** wildcard certificate `*.okta-lab.eeworx.dev`
covers all of them. In the default setup Caddy gets it from Let's Encrypt, which works at any depth.

**Certificate depth if you put Cloudflare's proxy or Tunnel in front:** Cloudflare's free Universal SSL covers
only `eeworx.dev` and its *first-level* names (`*.eeworx.dev`). `okta-lab.eeworx.dev` itself is covered,
but `ee-saml.okta-lab.eeworx.dev` is two levels deep and is **not** covered. That's true of any nested lab zone
(`*.okta-lab…`, `*.lab…`, `*.okta.lab…`). A nested zone needs its own wildcard edge certificate: Advanced
Certificate Manager (paid, Total TLS or an advanced certificate for `*.okta-lab.eeworx.dev`), or an uploaded
custom certificate. On free Universal SSL, set `LAB_DOMAIN=eeworx.dev` instead (names like
`ee-saml.eeworx.dev`; the trainer names then sit directly under eeworx.dev). The apps and scripts take any
`LAB_DOMAIN`.

## 1. Find out where eeworx.dev's DNS is managed

```bash
dig +short NS eeworx.dev        # Nov 24, 2026: ns-cloud-e1..e4.googledomains.com (Google's nameservers)
```

These nameservers are used both by **Google Cloud DNS** zones and by domains moved from Google Domains to
**Squarespace Domains**. Check which one you have:

- **Google Cloud DNS** (zone in one of your GCP projects, under Network services > Cloud DNS): use `LAB_TLS_MODE=gcloud`.
- **Squarespace Domains** (or another registrar console with no DNS API): Caddy can't create the DNS-01 TXT record
  there. Delegate only `okta-lab.eeworx.dev` to a Cloud DNS zone (step 3b) and use `gcloud`. Or move the
  whole zone to Cloudflare (free) and use `LAB_TLS_MODE=cloudflare`.

## 2. VPS

- Any provider; Ubuntu 24.04 or Debian 13, **2 vCPU / 4 GB RAM / 20 GB**, region close to the class (e.g. Mumbai or Chennai).
- Install Docker Engine and the Compose plugin (https://docs.docker.com/engine/install/).
- Firewall: allow 22 (your IP only), **80/tcp, 443/tcp, 443/udp**. Allow **7000/tcp** only if you want frpc's direct
  mode as a fallback; otherwise remove that port from `docker-compose.yml`.

## 3. DNS records

### 3a. Records (in the zone that holds okta-lab.eeworx.dev)

| Name | Type | Value | TTL |
|---|---|---|---|
| `okta-lab.eeworx.dev` | A | VPS IPv4 | 300 |
| `*.okta-lab.eeworx.dev` | A | VPS IPv4 (or CNAME `okta-lab.eeworx.dev`) | 300 |
| `okta-lab.eeworx.dev` | AAAA | VPS IPv6 (optional, only if the VPS really serves IPv6) | 300 |
| `okta-lab.eeworx.dev` | CAA | `0 issue "letsencrypt.org"` (optional) | 3600 |

Check: `dig +short anything.okta-lab.eeworx.dev` returns the VPS address.

### 3b. Only if the registrar has no DNS API: delegate okta-lab.eeworx.dev to Cloud DNS

```bash
gcloud dns managed-zones create okta-lab-eeworx-dev --dns-name=okta-lab.eeworx.dev. --description="Okta labs"
gcloud dns managed-zones describe okta-lab-eeworx-dev --format='value(nameServers)'   # four ns-cloud-*.googledomains.com
```

At the registrar, add **NS records for `okta-lab`** pointing to those four servers. Then create the 3a records inside
the `okta-lab-eeworx-dev` zone: `@` and `*` A records.

## 4. Credentials for the wildcard certificate (DNS-01)

A wildcard certificate can only be issued by DNS-01. It also keeps you under Let's Encrypt's limit of
50 new certificates per registered domain per week, which 5 trainer names plus 5 per participant would exceed.

**gcloud mode**: a service account that may change records in that one project:

```bash
PROJECT=<your-project-id>
gcloud iam service-accounts create caddy-dns --project $PROJECT --display-name "Caddy DNS-01 for okta-lab.eeworx.dev"
gcloud projects add-iam-policy-binding $PROJECT \
  --member "serviceAccount:caddy-dns@$PROJECT.iam.gserviceaccount.com" --role roles/dns.admin
gcloud iam service-accounts keys create gcp-dns.json --iam-account caddy-dns@$PROJECT.iam.gserviceaccount.com
# copy gcp-dns.json to the VPS: lab-code/https-lab/vps/secrets/gcp-dns.json (chmod 600), then delete your local copy
```

For least privilege, use a project that holds only DNS zones, or a custom role with `dns.changes.create`,
`dns.changes.get`, `dns.managedZones.list`, `dns.resourceRecordSets.create/delete/list/update`.

**cloudflare mode**: Cloudflare dashboard > My Profile > API Tokens > Create Token > "Edit zone DNS",
zone `eeworx.dev` only. Put it in `.env` as `CF_API_TOKEN`.

## 5. Configure and start

```bash
# on the VPS, with lab-code.zip unpacked
cd lab-code/https-lab/vps
cp .env.example .env && cp trainer.env.example trainer.env && chmod 600 .env trainer.env
openssl rand -hex 24          # paste as FRP_TOKEN in .env
nano .env                     # LAB_DOMAIN, ACME_EMAIL, LAB_TLS_MODE, GCP_PROJECT (or CF_API_TOKEN), FRP_TOKEN
nano trainer.env              # your trainer org: SAML metadata URL, OIDC issuer/client, audience, HOOK_SECRET
docker compose up -d --build  # first build ~5 min (Caddy plugins, Maven)
docker compose logs -f caddy  # wait for: certificate obtained successfully  "*.okta-lab.eeworx.dev"
./smoke-test.sh               # all lines OK
```

To try it before DNS is ready, set `LAB_TLS_MODE=internal` (Caddy's own CA) and run the smoke test with
`CURL_OPTS="--cacert root.crt --resolve saml.okta-lab.eeworx.dev:443:127.0.0.1 …"`. Copy the root
certificate out with `docker compose cp caddy:/data/caddy/pki/authorities/local/root.crt .`. Switch to `gcloud` or
`cloudflare` afterwards and run `docker compose up -d` again.

Compose files: on a standalone VPS add `COMPOSE_FILE=docker-compose.yml:docker-compose.public.yml` to `.env` (publishes
80/443/7000). The compose files are plain YAML on purpose, with no anchors or `!reset` tags, so hosting panels that parse
them (such as Hostinger Docker Manager) can read them.

The OIDC web app (`oidc-client`) and the Orders API (`orders-api`) fetch their issuer's discovery document at startup.
They are in compose profile `okta`. Once `trainer.env` has a real issuer, client ID and secret, add
`COMPOSE_PROFILES=okta` to `.env` and run `docker compose up -d --build`. Until then, Caddy answers their names with a 503
"not running yet" page over valid TLS, and the smoke test reports those lines as SKIP.

Optional: to run the Spring Boot SAML SP (`day01-saml-sp-spring`) as the trainer demo at `saml.$LAB_DOMAIN` instead of
the Node SP, append `docker-compose.saml-spring.yml` to `COMPOSE_FILE` and run `docker compose up -d --build saml-sp`.
The hostname, port and `trainer.env` do not change. The default stack stays on the Node SP if you omit the overlay.

## 5b. No DNS API credentials, or a server that already runs Traefik on 80/443 (how mgw-server runs)

There's no wildcard here: every name gets its own Let's Encrypt certificate **on demand** on its first HTTPS request.
The Caddy ask endpoint only allows the apex, `<app>`, `frp` and `<px>-<app>` names, so random names can't burn the rate
limit (50 new certificates per week per registered domain, shared with everything else under eeworx.dev).

```bash
# .env
CADDYFILE=Caddyfile.http01
ACME_CHALLENGE=alpn          # Traefik keeps port 80; Caddy proves control with TLS-ALPN-01 on 443
# ACME_CHALLENGE=http        # standalone VPS where this Caddy owns 80 and 443 (with docker-compose.public.yml)
ACME_CA=https://acme-v02.api.letsencrypt.org/directory   # staging: https://acme-staging-v02.api.letsencrypt.org/directory
COMPOSE_FILE=docker-compose.yml:docker-compose.traefik.yml
```

`docker-compose.traefik.yml` adds Docker labels only. Traefik's Docker provider then passes TLS for `LAB_DOMAIN` names
straight through to Caddy by SNI. No Traefik file is edited and no other hostname is affected. Caddy waits 15 s before
starting so that Traefik has registered the route before the first challenge. After `docker compose up -d`, run
`./smoke-test.sh` once: it warms up the trainer certificates. Each participant name gets its certificate the first time
that participant opens it, which takes about 3-5 s.

Requirements and pitfalls (all seen on mgw-server):
- Traefik ≥ 3.1 only lets TLS-ALPN-01 through to a passthrough router while it has no TLS-challenge resolver of its own.
  An HTTP-01 resolver is fine. Otherwise set `entryPoints.websecure.allowACMEByPass=true` on Traefik, or use alternative B.
- If dockerd restarts (for example when unattended-upgrades updates docker-ce), a Traefik container that bind-mounts
  `/var/run/docker.sock` keeps a stale socket. It keeps serving its old routes but never sees new containers. Its log
  shows `Cannot connect to the Docker daemon`. Fix: `docker restart <traefik container>` (a few seconds of downtime).
- Alternative B: Traefik terminates TLS itself with its own resolver. Use `CADDYFILE=Caddyfile.traefik-tls`, set
  `LAB_PREFIXES="ee jd …"`, run `./traefik-labels.sh`, and set
  `COMPOSE_FILE=docker-compose.yml:docker-compose.traefik-tls.yml`. Participant prefixes must be known in advance
  (one certificate per prefix). Not used on mgw-server.

## 6. Okta settings for your demo apps (trainer org)

| Okta app | Setting | Value |
|---|---|---|
| SAML 2.0 app (demo of Lab 1.1) | Single sign-on URL | `https://saml.okta-lab.eeworx.dev/saml/acs` |
| | Audience URI (SP Entity ID) | `https://saml.okta-lab.eeworx.dev/saml/metadata` |
| OIDC Web app (demo of Lab 1.2) | Sign-in redirect URI | `https://oidc.okta-lab.eeworx.dev/login/oauth2/code/okta` |
| | Sign-out redirect URI | `https://oidc.okta-lab.eeworx.dev` |
| Event hook (Lab 6.2) | URL | `https://event-hook.okta-lab.eeworx.dev/okta/events` |
| Token inline hook (Lab 6.3) | URL | `https://token-hook.okta-lab.eeworx.dev/okta/token` |

Participants use the same values with their prefix, e.g. `https://jd-saml.okta-lab.eeworx.dev/saml/acs`.
`participant/lab-tunnel.sh --urls` prints them for any `PX`.

After changing `trainer.env`, run `docker compose up -d` (the containers are recreated with the new values).

## 7. Participants

- Day 0 email (private, per participant): their prefix `PX` and the class `FRP_TOKEN`. Ask them to run
  `lab-tunnel.sh` once (Lab 0.2) and confirm `start proxy success`.
- Shared org, Day 6: you can create each participant's event hook and token hook ahead of time, because the URLs
  are fixed. In class you only set each secret and click Verify.
- The token is shared by the class, so a participant could take another's name by starting first (frps answers
  "proxy already exists" to the second one). It's a classroom convenience, not an access control: rotate
  `FRP_TOKEN` for every cohort, and keep real data out of the lab apps.

## 8. Operations

- Logs: `docker compose logs -f frps` shows each participant's connection and proxies.
- Rotate the participant token: edit `FRP_TOKEN` in `.env`, then `docker compose up -d frps`.
- Update apps after editing lab code: `docker compose up -d --build`.
- After the course: `docker compose down`. To retire the setup, also delete the DNS records and the
  `caddy-dns` service-account key (`gcloud iam service-accounts keys list/delete`).
- Certificates renew automatically (Caddy, about 30 days before expiry). They're stored in the `caddy_data` volume.

## 9. Troubleshooting

| Symptom | Check |
|---|---|
| Caddy log: `timed out waiting for record to fully propagate` / `no zone found` | Wrong project or zone, or the key can't change records; for a delegated zone, the NS records at the registrar. |
| Browser shows the frps "not connected" page (HTTP 404) | That participant's `lab-tunnel.sh` isn't running (or was started without that app), the app on that port isn't running on the laptop, or their PX differs from the name in Okta. |
| frpc: `token in login doesn't match` | FRP_TOKEN typo or old token. |
| frpc: `x509: certificate signed by unknown authority` | Corporate TLS inspection: `FRP_CA_FILE=<proxy CA bundle>`, or use the local mkcert fallback. |
| Redirect URI in the address bar is `http://...` | `APP_BASE_URL` not exported, or the app isn't behind Caddy/the tunnel. |
| SAML SP: "SAML response rejected" | ACS or Audience in Okta differ from the SP home page; metadata URL of another app. |
