// Lab 4.1 stretch: OAuth for Okta with the SDK. The SDK signs the private_key_jwt client assertion,
// calls {OKTA_DOMAIN}/oauth2/v1/token (org authorization server) with client_credentials, caches the
// access token and sends "Authorization: Bearer ..." on every Management API call.
//
// Prerequisites (one-time, Admin Console; see README "Create the service app"):
//   API Services app {px}-Lab API Service, Client authentication = Public key / Private key,
//   Okta API Scopes granted (okta.users.read, okta.groups.read, okta.logs.read ...), and an admin role
//   assigned by the trainer. DPoP must be off for this lab.
//
// Env:
//   OKTA_DOMAIN            https://{yourOktaDomain}
//   OKTA_CLIENT_ID         the service app's client ID
//   OKTA_KEY_ID            the key's kid (Admin Console > app > General > Public keys)
//   OKTA_PRIVATE_KEY_FILE  path to the private key (PEM PKCS#1/PKCS#8, or JWK .json). chmod 600, never commit
//   OKTA_SCOPES            space-separated, must be a subset of the granted scopes (default "okta.users.read okta.groups.read")
//
// Run: node oauth-for-okta.mjs
import okta from "@okta/okta-sdk-nodejs";
import { readFileSync } from "node:fs";

const { OKTA_DOMAIN, OKTA_CLIENT_ID, OKTA_KEY_ID, OKTA_PRIVATE_KEY_FILE } = process.env;
if (!OKTA_DOMAIN || !OKTA_CLIENT_ID || !OKTA_PRIVATE_KEY_FILE) {
  console.error("Set OKTA_DOMAIN, OKTA_CLIENT_ID, OKTA_KEY_ID and OKTA_PRIVATE_KEY_FILE (see the header).");
  process.exit(2);
}
const scopes = (process.env.OKTA_SCOPES || "okta.users.read okta.groups.read").split(/\s+/);

const client = new okta.Client({
  orgUrl: OKTA_DOMAIN,
  authorizationMode: "PrivateKey",
  clientId: OKTA_CLIENT_ID,
  keyId: OKTA_KEY_ID,
  scopes,
  privateKey: readFileSync(OKTA_PRIVATE_KEY_FILE, "utf8"),
});

try {
  let n = 0;
  for await (const u of await client.userApi.listUsers({ limit: 5 })) {
    console.log(`${u.status.padEnd(12)} ${u.profile.login}`);
    if (++n >= 5) break;
  }
  console.log(n ? `OK: Bearer token with scopes [${scopes.join(" ")}] works.` :
    "Empty list: the token works, but the service app probably has no admin role yet (ask the trainer).");
  if (scopes.includes("okta.groups.read")) {
    for await (const g of await client.groupApi.listGroups({ limit: 3 })) { console.log(`group: ${g.profile.name}`); break; }
  }
} catch (e) {
  // Typical: 400/401 invalid_client (wrong kid/key/clientId), 400 invalid_scope / consent_required
  // (scope not granted on the Okta API Scopes tab), 403 E0000006 (scope OK but admin role lacks permission).
  if (e.name === "HttpError" && e.status === 401) {   // the SDK reports token-endpoint failures as a bare HTTP 401
    // The SDK doesn't surface the token endpoint's JSON body; check these in order:
    console.error(`Token request failed (HTTP ${e.status}). Check: OKTA_CLIENT_ID, OKTA_KEY_ID matches the key in Okta,` +
      " the private key belongs to that public key, every scope in OKTA_SCOPES is granted on the Okta API Scopes tab," +
      " and 'Require DPoP' is off. Run ../../day04-oauth-service-app/get-token.mjs to see Okta's exact error.");
  } else {
    console.error(`HTTP ${e.status ?? ""} ${e.errorCode || ""} ${e.errorSummary || e.message}`);
  }
  process.exit(1);
}
