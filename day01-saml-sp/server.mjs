// Day 1 - Labs 1.1 and 1.4: a minimal SAML 2.0 service provider (SP) for your {px}-Lab SAML Test app.
// It gives Okta a real HTTPS Assertion Consumer Service (ACS), validates the signed response and shows
// the NameID and attributes (costCenter appears here in Lab 1.4).
//
//   npm install
//   export APP_BASE_URL=https://{px}-saml.okta-lab.eeworx.dev   # your public HTTPS name (see https-lab/README.md)
//   export OKTA_SAML_METADATA_URL=https://{yourOktaDomain}/app/{appId}/sso/saml/metadata   # Sign On tab > Metadata URL
//   node server.mjs        # listens on :8084 (PORT); HTTPS comes from Caddy / the lab tunnel
//
// Okta app settings (derived from APP_BASE_URL; GET / prints them):
//   Single sign-on URL (ACS)   = $APP_BASE_URL/saml/acs
//   Audience URI (SP Entity ID) = $APP_BASE_URL/saml/metadata   (or SAML_SP_ENTITY_ID)
//   Single Logout URL           = $APP_BASE_URL/saml/slo        (optional, needs SP_CERT_FILE/SP_KEY_FILE)
// Without APP_BASE_URL the app derives its base URL from X-Forwarded-Proto/X-Forwarded-Host (trust proxy).
// Local fallback without a proxy: TLS_CERT_FILE/TLS_KEY_FILE (e.g. mkcert) make it listen with HTTPS itself.
import express from "express";
import fs from "node:fs";
import http from "node:http";
import https from "node:https";
import { randomBytes } from "node:crypto";
import { SAML, ValidateInResponseTo } from "@node-saml/node-saml";

const PORT = Number(process.env.PORT || 8084);
const BASE = (process.env.APP_BASE_URL || "").replace(/\/+$/, "");
const read = (f) => (f ? fs.readFileSync(f, "utf8") : undefined);
const SP_CERT = read(process.env.SP_CERT_FILE);   // optional: signs AuthnRequests / LogoutRequests (needed for Okta SLO)
const SP_KEY = read(process.env.SP_KEY_FILE);

const app = express();
app.set("trust proxy", true);                       // honour X-Forwarded-Proto / X-Forwarded-Host from Caddy or frp
app.use(express.urlencoded({ extended: false, limit: "512kb" }));

const baseUrl = (req) => BASE || `${req.protocol}://${req.host}`;
const urls = (base) => ({
  acs: `${base}/saml/acs`,
  entityId: process.env.SAML_SP_ENTITY_ID || `${base}/saml/metadata`,
  slo: `${base}/saml/slo`,
  metadata: `${base}/saml/metadata`,
});

// ---- IdP (Okta) settings: from the app's metadata URL, or set by hand -------------------------------
let idp = null;
function parseIdpMetadata(xml) {
  const attr = (re) => (xml.match(re) || [])[1];
  return {
    entityId: attr(/entityID="([^"]+)"/),
    ssoUrl: attr(/SingleSignOnService[^>]*Binding="urn:oasis:names:tc:SAML:2.0:bindings:HTTP-Redirect"[^>]*Location="([^"]+)"/)
         || attr(/SingleSignOnService[^>]*Location="([^"]+)"/),
    sloUrl: attr(/SingleLogoutService[^>]*Location="([^"]+)"/),
    cert: (attr(/<(?:ds:|md:)?X509Certificate>([^<]+)</) || "").replace(/\s+/g, ""),
  };
}
async function loadIdp() {
  if (process.env.OKTA_SAML_METADATA_URL) {
    const res = await fetch(process.env.OKTA_SAML_METADATA_URL);
    if (!res.ok) throw new Error(`metadata URL returned HTTP ${res.status}`);
    idp = parseIdpMetadata(await res.text());
  } else if (process.env.OKTA_SAML_METADATA_FILE) {
    idp = parseIdpMetadata(fs.readFileSync(process.env.OKTA_SAML_METADATA_FILE, "utf8"));
  } else if (process.env.IDP_SSO_URL && process.env.IDP_CERT) {
    idp = { entityId: process.env.IDP_ENTITY_ID, ssoUrl: process.env.IDP_SSO_URL, sloUrl: process.env.IDP_SLO_URL,
            cert: process.env.IDP_CERT.replace(/-----[^-]+-----|\s+/g, "") };
  }
  if (idp && (!idp.ssoUrl || !idp.cert)) throw new Error("IdP metadata has no SingleSignOnService or X509Certificate");
}

const samlCache = new Map();                        // one SAML object per base URL (stable when APP_BASE_URL is set)
function saml(req) {
  if (!idp) throw new Error("No IdP configured: set OKTA_SAML_METADATA_URL (Okta app > Sign On > Metadata URL)");
  const u = urls(baseUrl(req));
  if (!samlCache.has(u.acs)) {
    samlCache.set(u.acs, new SAML({
      callbackUrl: u.acs, issuer: u.entityId, audience: u.entityId,
      entryPoint: idp.ssoUrl, logoutUrl: idp.sloUrl || idp.ssoUrl, logoutCallbackUrl: u.slo,
      idpIssuer: idp.entityId || undefined, idpCert: idp.cert,
      identifierFormat: "urn:oasis:names:tc:SAML:1.1:nameid-format:emailAddress",
      wantAssertionsSigned: true, wantAuthnResponseSigned: false,   // Okta signs the assertion (and by default the response)
      validateInResponseTo: ValidateInResponseTo.ifPresent,         // IdP-initiated (dashboard tile) has no InResponseTo
      acceptedClockSkewMs: 120000, disableRequestedAuthnContext: true,
      ...(SP_KEY ? { privateKey: SP_KEY, publicCert: SP_CERT, signatureAlgorithm: "sha256" } : {}),
    }));
  }
  return samlCache.get(u.acs);
}

// ---- tiny in-memory session (lab only) --------------------------------------------------------------
const sessions = new Map();
const sid = (req) => (req.get("cookie") || "").match(/(?:^|;\s*)labsaml=([a-f0-9]{32})/)?.[1];
const esc = (s) => String(s ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
const page = (title, body) => `<!doctype html><meta charset="utf-8"><title>${esc(title)}</title>
<style>body{font:15px system-ui,sans-serif;max-width:900px;margin:2em auto;padding:0 1em}code,pre{background:#f4f4f4;padding:2px 4px}
pre{padding:1em;overflow:auto;white-space:pre-wrap}table{border-collapse:collapse}td,th{border:1px solid #ccc;padding:4px 8px;text-align:left}</style>
<h1>${esc(title)}</h1>${body}`;

app.get("/healthz", (_req, res) => res.json({ status: "ok", app: "saml-sp", idpConfigured: !!idp }));

app.get("/", (req, res) => {
  const u = urls(baseUrl(req));
  const s = sessions.get(sid(req));
  const who = s ? `<p>Signed in as <b>${esc(s.nameID)}</b> (${esc(s.nameIDFormat)}). <a href="/logout">Sign out</a></p>
    <h2>Attributes</h2><table>${Object.entries(s.attributes).map(([k, v]) => `<tr><th>${esc(k)}</th><td>${esc(Array.isArray(v) ? v.join(", ") : v)}</td></tr>`).join("") || "<tr><td>(none)</td></tr>"}</table>
    <h2>Assertion XML</h2><pre>${esc(s.assertionXml)}</pre>`
    : `<p>Not signed in. <a href="/saml/login">Sign in with Okta (SP-initiated)</a>, or click the tile on your Okta dashboard (IdP-initiated).</p>`;
  res.type("html").send(page("Okta lab SAML SP", `${who}
    <h2>Values for your Okta SAML app</h2><table>
    <tr><th>Single sign-on URL (ACS)</th><td><code>${esc(u.acs)}</code></td></tr>
    <tr><th>Audience URI (SP Entity ID)</th><td><code>${esc(u.entityId)}</code></td></tr>
    <tr><th>Single Logout URL (optional)</th><td><code>${esc(u.slo)}</code></td></tr>
    <tr><th>SP metadata</th><td><a href="/saml/metadata">${esc(u.metadata)}</a></td></tr>
    <tr><th>IdP configured</th><td>${idp ? esc(idp.entityId || idp.ssoUrl) : "no: set OKTA_SAML_METADATA_URL"}</td></tr></table>`));
});

app.get("/saml/metadata", (req, res, next) => {
  try {
    const u = urls(baseUrl(req));
    const s = idp ? saml(req) : new SAML({ callbackUrl: u.acs, issuer: u.entityId, idpCert: "unused", logoutCallbackUrl: u.slo,
      identifierFormat: "urn:oasis:names:tc:SAML:1.1:nameid-format:emailAddress" });
    res.type("application/samlmetadata+xml").send(s.generateServiceProviderMetadata(null, SP_CERT || null));
  } catch (e) { next(e); }
});

app.get("/saml/login", async (req, res, next) => {
  try { res.redirect(await saml(req).getAuthorizeUrlAsync(String(req.query.RelayState || "/"), {})); } catch (e) { next(e); }
});

app.post("/saml/acs", async (req, res) => {
  try {
    const { profile, loggedOut } = await saml(req).validatePostResponseAsync(req.body);
    if (loggedOut || !profile) return res.redirect("/");
    const skip = new Set(["issuer", "sessionIndex", "nameID", "nameIDFormat", "nameQualifier", "spNameQualifier", "inResponseTo", "attributes"]);
    const attributes = Object.fromEntries(Object.entries(profile).filter(([k, v]) => !skip.has(k) && typeof v !== "function"));
    const id = randomBytes(16).toString("hex");
    sessions.set(id, { nameID: profile.nameID, nameIDFormat: profile.nameIDFormat, sessionIndex: profile.sessionIndex,
      issuer: profile.issuer, attributes, assertionXml: profile.getAssertionXml?.() || "" });
    console.log(`ACS ok: ${profile.nameID} from ${profile.issuer} attributes=${Object.keys(attributes).join(",") || "-"}`);
    res.set("Set-Cookie", `labsaml=${id}; Path=/; HttpOnly; Secure; SameSite=Lax`).redirect(303, "/");
  } catch (e) {
    console.error(`ACS rejected: ${e.message}`);
    res.status(400).type("html").send(page("SAML response rejected", `<p>${esc(e.message)}</p>
      <p>Check: ACS URL and Audience in Okta equal the values on <a href="/">the home page</a>; the metadata URL is this app's; clocks are in sync.</p>`));
  }
});

// Local sign-out always; SAML Single Logout only when the SP has a signing key (Okta requires signed LogoutRequests).
app.get("/logout", async (req, res, next) => {
  const id = sid(req); const s = sessions.get(id); sessions.delete(id);
  res.set("Set-Cookie", "labsaml=; Path=/; Max-Age=0; HttpOnly; Secure; SameSite=Lax");
  if (!s || !SP_KEY || !idp?.sloUrl) return res.redirect("/");
  try { res.redirect(await saml(req).getLogoutUrlAsync({ nameID: s.nameID, nameIDFormat: s.nameIDFormat, sessionIndex: s.sessionIndex }, "/", {})); }
  catch (e) { next(e); }
});
app.all("/saml/slo", (_req, res) => res.redirect("/"));   // Okta returns the LogoutResponse here

app.use((err, _req, res, _next) => { console.error(err.message); res.status(500).type("text").send(err.message); });

await loadIdp().catch((e) => { console.error(`IdP metadata not loaded: ${e.message}`); });
const tls = process.env.TLS_CERT_FILE && process.env.TLS_KEY_FILE;
const server = tls
  ? https.createServer({ cert: fs.readFileSync(process.env.TLS_CERT_FILE), key: fs.readFileSync(process.env.TLS_KEY_FILE) }, app)
  : http.createServer(app);
server.listen(PORT, () => {
  const local = `${tls ? "https" : "http"}://localhost:${PORT}`;
  console.log(`SAML SP listening on ${local}; public base URL: ${BASE || "(from X-Forwarded-* headers)"}`);
  if (BASE) console.log(`  ACS ${urls(BASE).acs}  Audience ${urls(BASE).entityId}`);
});
