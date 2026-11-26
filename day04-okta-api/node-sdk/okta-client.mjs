// Shared helper: builds an Okta Management SDK client from environment variables.
//
//   OKTA_DOMAIN        https://{yourOktaDomain}   (org URL, no -admin)
//   OKTA_API_TOKEN     SSWS API token (quick start / trainer demo). Never commit it.
//   PX                 your lab prefix, e.g. jd (default: wkshp)
//
// OAuth for Okta instead of SSWS (recommended): see oauth-for-okta.mjs, which builds the client with
// authorizationMode: 'PrivateKey'. If OKTA_CLIENT_ID and OKTA_PRIVATE_KEY_FILE are set, this helper does the same.
import okta from "@okta/okta-sdk-nodejs";
import { readFileSync } from "node:fs";

export const PX = process.env.PX || "wkshp";
const orgUrl = (process.env.OKTA_DOMAIN || "").replace(/\/$/, "");
if (!orgUrl) { console.error("Set OKTA_DOMAIN=https://{yourOktaDomain}"); process.exit(2); }

export function makeClient() {
  const { OKTA_CLIENT_ID, OKTA_PRIVATE_KEY_FILE, OKTA_KEY_ID, OKTA_API_TOKEN } = process.env;
  if (OKTA_CLIENT_ID && OKTA_PRIVATE_KEY_FILE) {
    return new okta.Client({
      orgUrl,
      authorizationMode: "PrivateKey",
      clientId: OKTA_CLIENT_ID,
      keyId: OKTA_KEY_ID,                                    // the key's kid from the app's Client Credentials section
      privateKey: readFileSync(OKTA_PRIVATE_KEY_FILE, "utf8"), // PEM or JWK JSON string
      scopes: (process.env.OKTA_SCOPES || "okta.users.read okta.groups.read okta.logs.read").split(/\s+/),
    });
  }
  if (!OKTA_API_TOKEN) { console.error("Set OKTA_API_TOKEN (SSWS) or OKTA_CLIENT_ID + OKTA_PRIVATE_KEY_FILE"); process.exit(2); }
  return new okta.Client({ orgUrl, token: OKTA_API_TOKEN });   // token => "Authorization: SSWS ..."
}

// Okta error bodies: { errorCode: "E0000xxx", errorSummary, errorId, errorCauses: [{ errorSummary }] }
export function explain(err) {
  if (err.name === "HttpError") return `HTTP ${err.status} from ${err.url} (no Okta error body: with OAuth for Okta this usually means the token request failed; check client id, kid, key and granted scopes)`;
  const s = err.status ?? err.code ?? "?";
  const causes = (err.errorCauses || []).map((c) => c.errorSummary).join("; ");
  return `HTTP ${s} ${err.errorCode || ""} ${err.errorSummary || err.message}${causes ? " | causes: " + causes : ""}${err.errorId ? " | errorId " + err.errorId : ""}`;
}
