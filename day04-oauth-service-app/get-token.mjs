// Day 4 - Lab 4.1: get a scoped Okta API access token with the Client Credentials grant
// (OAuth 2.0 service app, private_key_jwt client authentication).
// Usage:
//   npm install jose
//   export OKTA_DOMAIN=https://{yourOktaDomain}        # no -admin
//   export OKTA_CLIENT_ID={serviceAppClientId}
//   export OKTA_KEY_ID={kid shown in the app's PUBLIC KEYS table}
//   export OKTA_PRIVATE_KEY_FILE=./private-key.pem       # PEM or private JWK copied once from the Admin Console
//   export OKTA_SCOPES="okta.users.read okta.groups.read"
//   node get-token.mjs              -> prints the access token (pipe it into an env var)
import { readFile } from "node:fs/promises";
import { randomUUID, createPrivateKey } from "node:crypto";
import { SignJWT } from "jose";

const { OKTA_DOMAIN, OKTA_CLIENT_ID, OKTA_KEY_ID, OKTA_PRIVATE_KEY_FILE } = process.env;
const scopes = process.env.OKTA_SCOPES || "okta.users.read";
const tokenUrl = `${OKTA_DOMAIN}/oauth2/v1/token`;      // org authorization server: Okta API scopes

// Accepts a PEM (PKCS#8 "BEGIN PRIVATE KEY" or PKCS#1 "BEGIN RSA PRIVATE KEY") or a private JWK (.json)
const raw = await readFile(OKTA_PRIVATE_KEY_FILE, "utf8");
const key = raw.trim().startsWith("{")
  ? createPrivateKey({ key: JSON.parse(raw), format: "jwk" })
  : createPrivateKey(raw);

// Client assertion: iss = sub = client_id, aud = the token endpoint, exp <= 1 hour
const assertion = await new SignJWT({})
  .setProtectedHeader({ alg: "RS256", kid: OKTA_KEY_ID })
  .setIssuer(OKTA_CLIENT_ID)
  .setSubject(OKTA_CLIENT_ID)
  .setAudience(tokenUrl)
  .setIssuedAt()
  .setExpirationTime("5m")
  .setJti(randomUUID())
  .sign(key);

const res = await fetch(tokenUrl, {
  method: "POST",
  headers: { "Content-Type": "application/x-www-form-urlencoded", Accept: "application/json" },
  body: new URLSearchParams({
    grant_type: "client_credentials",
    scope: scopes,
    client_assertion_type: "urn:ietf:params:oauth:client-assertion-type:jwt-bearer",
    client_assertion: assertion,
  }),
});
const body = await res.json();
if (!res.ok) {
  console.error(`Token request failed (${res.status}):`, body);
  process.exit(1);
}
console.error(`Granted scopes: ${body.scope} | expires_in: ${body.expires_in}s`);
console.log(body.access_token);
