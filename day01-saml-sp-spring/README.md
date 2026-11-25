# Day 1 — SAML 2.0 service provider in Spring Boot

A Java companion to `day01-saml-sp/` (the Node SP). It presents the **same public contract**, so you can drop it into
Lab 1.1 / 1.4 without changing the Okta app:

| Setting | Value |
|---|---|
| Port | `8084` (`PORT`) |
| Single sign-on URL (ACS) | `$APP_BASE_URL/saml/acs` |
| Audience URI (SP Entity ID) | `$APP_BASE_URL/saml/metadata` (or `SAML_SP_ENTITY_ID`) |
| SP metadata | `GET /saml/metadata` |
| SP-initiated sign-in | `GET /saml/login` |
| Health | `GET /healthz` |

The pack already uses **Spring Boot 4.1.3** (same parent as `day01-spring-web-login`). SAML support comes from
Spring Security 7's `spring-security-saml2-service-provider` (OpenSAML 5). The custom ACS / metadata URL APIs also
exist on Spring Boot 3.4 / Spring Security 6.4 if you ever need to pin an older line.

## Okta app settings

Create a **SAML 2.0** app integration (Lab 1.1). On the General / SAML settings tab enter:

| Okta field | Value |
|---|---|
| Single sign-on URL | `https://{px}-saml.okta-lab.eeworx.dev/saml/acs` (trainer demo: `https://saml.okta-lab.eeworx.dev/saml/acs`) |
| Use this for Recipient URL and Destination URL | checked |
| Audience URI (SP Entity ID) | `https://{px}-saml.okta-lab.eeworx.dev/saml/metadata` |
| Default RelayState | leave blank (IdP-initiated lands on `/profile` after ACS) |
| Name ID format | **EmailAddress** |
| Application username | Okta username (email) |
| Single Logout URL (optional) | `https://{px}-saml.okta-lab.eeworx.dev/saml/slo` — only if you also set `SP_KEY_FILE` / `SP_CERT_FILE` |

Attribute statements (Lab 1.1 / 1.4). The `/profile` page lists every attribute it receives:

| Name | Name format | Value |
|---|---|---|
| `firstName` | Unspecified | `user.firstName` |
| `lastName` | Unspecified | `user.lastName` |
| `email` | Unspecified | `user.email` |
| `costCenter` | Unspecified | `user.costCenter` (Lab 1.4 — add the profile attribute first) |

Group attribute statement (shown in the Groups section of `/profile`):

| Name | Filter |
|---|---|
| `groups` | Starts with `{px}-` (or Matches regex `.*` in a demo org) |

Then open the Sign On tab and copy the **Metadata URL**. That is `OKTA_SAML_METADATA_URL`.

## How to run it

Requirements: JDK 17+ and Maven 3.9+ (the Docker image uses Temurin 21).

### Through the class tunnel (default)

Same hostnames as the Node SP. In one terminal:

```bash
export PX=jd FRP_TOKEN='…from the trainer…'
lab-code/https-lab/participant/lab-tunnel.sh --urls    # prints the Okta values
lab-code/https-lab/participant/lab-tunnel.sh saml
```

In another:

```bash
cd lab-code/day01-saml-sp-spring
export APP_BASE_URL=https://$PX-saml.okta-lab.eeworx.dev
export OKTA_SAML_METADATA_URL='https://{yourOktaDomain}/app/{appId}/sso/saml/metadata'
mvn spring-boot:run          # listens on :8084; HTTPS is terminated by Caddy on the VPS
```

Do not also run `day01-saml-sp` on 8084 — they share the port and the public name.

### Local HTTPS with mkcert (no tunnel)

```bash
lab-code/https-lab/local/https-local.sh
export SERVER_SSL_CERTIFICATE=file:$HOME/.okta-lab/tls/localhost.pem
export SERVER_SSL_CERTIFICATE_PRIVATE_KEY=file:$HOME/.okta-lab/tls/localhost-key.pem
unset APP_BASE_URL           # the app then uses https://localhost:8084
export OKTA_SAML_METADATA_URL='…'
mvn spring-boot:run
```

Okta values in this mode: ACS `https://localhost:8084/saml/acs`, Audience `https://localhost:8084/saml/metadata`.
Hooks cannot use mkcert (Okta cannot reach your laptop); this mode is fine for SAML because the browser, not Okta,
calls the ACS.

### Env vars (same names as the Node SP where they overlap)

| Variable | Purpose |
|---|---|
| `PORT` | Listen port, default `8084` |
| `APP_BASE_URL` | Public https base, e.g. `https://jd-saml.okta-lab.eeworx.dev`. Pins entity ID, ACS and AuthnRequest URLs. |
| `OKTA_SAML_METADATA_URL` | Okta app > Sign On > Metadata URL |
| `OKTA_SAML_METADATA_FILE` | Local metadata file (used by the pack's own tests; see `testdata/idp-metadata.xml`) |
| `SAML_SP_ENTITY_ID` | Override Audience / entity ID (defaults to `$APP_BASE_URL/saml/metadata`) |
| `IDP_SSO_URL`, `IDP_CERT`, `IDP_ENTITY_ID`, `IDP_SLO_URL` | Manual IdP settings if you have no metadata URL |
| `SP_KEY_FILE`, `SP_CERT_FILE` | Optional PKCS#8 key + X.509 cert (`./generate-sp-keypair.sh`). Enables signed AuthnRequests and SAML SLO. |
| `SERVER_SSL_CERTIFICATE`, `SERVER_SSL_CERTIFICATE_PRIVATE_KEY` | Native TLS, same as the other Spring lab apps |

Without `APP_BASE_URL`, URLs come from the request. Behind Caddy or the lab tunnel, `X-Forwarded-Proto` / `X-Forwarded-Host`
make that the public https name (`server.forward-headers-strategy=framework`). On `http://localhost:8084` with neither,
the ACS would be http — Okta will reject it, and the common-errors section below covers that.

The app starts even if the IdP metadata is missing: `/healthz` and `/saml/metadata` still work, and the home page tells
you to set `OKTA_SAML_METADATA_URL`.

## Pages

- `GET /` — public home page: login button, the values to paste into Okta, and a sign-out form when you are signed in.
- `GET /profile` — protected. Shows NameID, session index, groups, and every SAML attribute.
- `GET /saml/login` — starts SP-initiated SSO (redirect to Okta with an `AuthnRequest`).
- `POST /saml/acs` — Assertion Consumer Service (SP- and IdP-initiated).
- `POST /logout` — **local logout** by default (clears the Spring session). SAML Single Logout is optional: see below.

**IdP-initiated login** (the Okta dashboard tile) works with this app. Okta POSTs a Response to `/saml/acs` with no
`InResponseTo`. Spring Security looks up the registration by the Response Issuer, which is why the metadata URL must
be this Okta app's. This was not verified against a live Okta org (only the AuthnRequest / metadata path was exercised
on the box).

**Single Logout.** Okta requires signed `LogoutRequest`s, so SLO is off until you set `SP_KEY_FILE` and `SP_CERT_FILE`.
Without them, `/logout` only ends the app session — the Okta session stays, and a second visit may sign you back in
silently. With the keypair, `/logout` sends a signed LogoutRequest and Okta returns a LogoutResponse to `/saml/slo`
(HTTP-POST). Enter that URL in the Okta app and upload `sp-certificate.pem` if Okta asks for a signature certificate.
SLO against a real Okta org has not been verified.

## Swapping it into the trainer stack

The default VPS compose file still builds `saml-sp` from `day01-saml-sp` (Node). To serve this app at
`https://saml.okta-lab.eeworx.dev` instead, append the overlay — do not change the base compose file:

```bash
# on the VPS, in https-lab/vps/.env, add the overlay to whatever COMPOSE_FILE you already have, e.g.
COMPOSE_FILE=docker-compose.yml:docker-compose.traefik.yml:docker-compose.saml-spring.yml
docker compose up -d --build saml-sp
```

`docker-compose.saml-spring.yml` only replaces the `saml-sp` build context and healthcheck. The hostname, port,
`APP_BASE_URL` and `trainer.env` are unchanged. Caddy still routes `saml.$LAB_DOMAIN` to `saml-sp:8084`.

## Code walkthrough (the file to teach from is `SecurityConfig.java`)

Spring Security's SAML 2.0 model uses two terms that map onto Okta's:

- **Relying party (RP / SP)** — this app. Its entity ID is the Audience URI. Its ACS is the Single sign-on URL.
- **Asserting party (AP / IdP)** — Okta. Loaded from `OKTA_SAML_METADATA_URL` into a `RelyingPartyRegistration`.

A `RelyingPartyRegistration` is one SP + IdP pair. This lab uses a single registration id, `okta`.

Spring's **defaults** are deliberately different from the Node SP and from what the participant guide already prints:

| | Spring Security default | This app (and the Node SP, and the guide) |
|---|---|---|
| ACS | `/login/saml2/sso/{registrationId}` | `/saml/acs` |
| Metadata / entity ID | `/saml2/service-provider-metadata/{registrationId}` | `/saml/metadata` |
| Start SSO | `/saml2/authenticate/{registrationId}` | `/saml/login` |

The overrides are in `SecurityConfig`:

1. `loginProcessingUrl("/saml/acs")` — the filter that accepts the SAML Response. Because the path has no
   `{registrationId}`, Spring resolves the registration from the in-flight `AuthnRequest` (`InResponseTo`) or, for
   IdP-initiated, from the Response Issuer.
2. `saml2Metadata(...).metadataUrl("/saml/metadata")` plus a `RequestMatcherMetadataResponseResolver` so metadata is
   published at that exact path. The XML is built from the registration, with `{baseUrl}` filled from the request.
3. An `OpenSaml5AuthenticationRequestResolver` bound to `GET /saml/login`. It defaults the registration to `okta`,
   and a customizer clears `RequestedAuthnContext` (Okta is happier without it; the Node SP does the same).

`{baseUrl}` is the scheme, host and port Spring sees on the request. `SamlSpApplication` installs the same
`BaseUrlFilter` as the OIDC lab app: when `APP_BASE_URL` is set, `getScheme()` / `getServerName()` / `isSecure()`
return that URL, so the metadata ACS and the AuthnRequest's `AssertionConsumerServiceURL` come out as https even if
you curl the app on `http://127.0.0.1:8084`. Without `APP_BASE_URL`, `server.forward-headers-strategy=framework`
honours `X-Forwarded-Proto` and `X-Forwarded-Host` from Caddy or the tunnel.

**Session cookie.** The ACS is a cross-site POST from Okta. A `SameSite=Lax` session cookie would be dropped, the
stored `AuthnRequest` would be missing, and SP-initiated login would fail with an `InResponseTo` error. When
`APP_BASE_URL` is https (or native TLS is on), the app sets the session cookie to `SameSite=None; Secure`. On plain
`http://localhost` it stays `Lax` — browsers reject `None` without `Secure`.

**Clock skew** is two minutes (`AssertionValidator`, same as the Node SP).

Optional signing keys are loaded from `SP_KEY_FILE` / `SP_CERT_FILE` into `signingX509Credentials` and
`decryptionX509Credentials`. The basic lab does not need them.

`HomeController` is the HTML: `/` (public), `/profile` (NameID, session indexes, groups, all attributes) and `/healthz`.

## Common errors

**`InResponseTo` / "authentication request not found".** Usually the session cookie did not come back on the ACS POST.
Confirm `APP_BASE_URL` starts with `https://` (so the cookie is `SameSite=None; Secure`), that you are not mixing
`http://` and `https://` hosts, and that you are not blocking cookies. Starting sign-in in one browser and finishing
in another will also fail this check. IdP-initiated has no `InResponseTo`, so a tile click can succeed when
SP-initiated fails — that is a clue.

**Clock skew.** "The assertion is not valid yet / has expired." The app allows two minutes. Check the laptop and the
Okta org (UTC) are in sync; a badly wrong system clock is the usual cause.

**Wrong audience.** "The audience is invalid." The Audience URI in Okta must be exactly the entity ID this app
publishes — `$APP_BASE_URL/saml/metadata` (no trailing slash, https not http). The home page and `GET /saml/metadata`
show the value Spring is actually using.

**HTTP ACS behind the proxy.** If `APP_BASE_URL` is unset and the proxy does not send `X-Forwarded-Proto: https`,
metadata and AuthnRequests will advertise `http://…/saml/acs`. Okta will refuse to redirect there, or the Response
`Destination` will not match. Set `APP_BASE_URL` (preferred) or fix the forwarded headers. The lab tunnel adds
`X-Forwarded-Proto: https` because frps does not forward Caddy's.

**Metadata URL is a different app.** Sign-in fails signature or issuer checks. `OKTA_SAML_METADATA_URL` must be the
Metadata URL of the SAML app whose ACS and Audience you just entered, not an OIDC app and not a neighbour's `{px}-` app.

**Signed AuthnRequest required, no key.** Some IdP metadata sets `WantAuthnRequestsSigned="true"`. Okta's usually does
not. If you see a signature error on the way *to* Okta, generate a keypair and set `SP_KEY_FILE` / `SP_CERT_FILE`.

## What's in this folder

```
day01-saml-sp-spring/
  README.md
  pom.xml
  Dockerfile                  multi-stage (Maven 3.9 + Temurin 21 JRE); curl is in the runtime image for healthchecks
  generate-sp-keypair.sh      optional PKCS#8 key + cert; not required for the basic lab
  testdata/idp-metadata.xml   dummy IdP metadata for local checks (no private key)
  src/main/java/com/example/samlsp/
    SamlSpApplication.java    main, BaseUrlFilter, SameSite cookie on https
    SecurityConfig.java       teach from this file
    HomeController.java
  src/main/resources/templates/  home.html, profile.html
```

OpenSAML is not on Maven Central. The POM adds the Shibboleth releases repository
(`https://build.shibboleth.net/maven/releases/`). Keep private keys and `trainer.env` out of Git and out of the zip.
