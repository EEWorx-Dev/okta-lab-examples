// Plain-JS Authorization Code + PKCE (RFC 7636) against an Okta custom authorization server.
// No SDK on purpose, so every step is visible. In production prefer @okta/okta-auth-js.
const cfg = window.LAB_CONFIG;
const redirectUri = location.origin + "/";
const $ = (id) => document.getElementById(id);
const show = (obj, cls) => { $("result").textContent = typeof obj === "string" ? obj : JSON.stringify(obj, null, 2); $("result").className = cls || ""; };

const CHANNEL_KEY = "labChannel";
const MOBILE_CLIENT_ID = cfg.mobileClientId || "0oa1abh6qd0xDfVR0698";
const MOBILE_SCOPES = cfg.mobileScopes || "openid profile email offline_access orders:read";

function urlClient() {
  const c = new URLSearchParams(location.search).get("client");
  if (c === "mobile") return "mobile";
  if (c === "web") return "web";
  return null;
}

function channel() {
  const fromUrl = urlClient();
  if (fromUrl) {
    sessionStorage.setItem(CHANNEL_KEY, fromUrl);
    return fromUrl;
  }
  return sessionStorage.getItem(CHANNEL_KEY) === "mobile" ? "mobile" : "web";
}

function channelCfg() {
  return channel() === "mobile"
    ? { id: "mobile", clientId: MOBILE_CLIENT_ID, scopes: MOBILE_SCOPES, label: "Channel: Mobile (read-only)", other: "Switch to Web" }
    : { id: "web", clientId: cfg.clientId, scopes: cfg.scopes, label: "Channel: Web", other: "Switch to Mobile (read-only)" };
}

function channelPath() {
  return channel() === "mobile" ? "/?client=mobile" : "/";
}

function applyChannelUi() {
  const ch = channelCfg();
  const banner = $("channel-banner");
  if (banner) {
    banner.className = ch.id;
    $("channel-label").textContent = ch.label;
    $("switch-channel").textContent = ch.other;
  }
  const scopes = $("scopes");
  if (scopes) {
    scopes.value = ch.scopes;
    scopes.readOnly = ch.id === "mobile";
    scopes.title = ch.id === "mobile" ? "Mobile channel is limited to orders:read" : "";
  }
  // Keep the visible URL in sync after callbacks / logout (don't clobber ?code=...).
  const p = new URLSearchParams(location.search);
  if (!p.get("code") && !p.get("error") && location.pathname + location.search !== channelPath()) {
    history.replaceState({}, "", channelPath());
  }
}

const b64url = (bytes) => btoa(String.fromCharCode(...new Uint8Array(bytes))).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
const random = (n = 32) => b64url(crypto.getRandomValues(new Uint8Array(n)));
const decode = (jwt) => { try { return JSON.parse(atob(jwt.split(".")[1].replace(/-/g, "+").replace(/_/g, "/"))); } catch { return {}; } };
let meta; // discovery document
let refreshToken = null; // kept in memory only, not sessionStorage. Lost on reload; sign in again to demo refresh.
async function discovery() { return meta ||= await (await fetch(cfg.issuer + "/.well-known/openid-configuration")).json(); }

function persistTokens(t) {
  // access / id tokens stay in sessionStorage so the API buttons survive a reload.
  // the refresh token is stripped and held only in the refreshToken variable.
  if (t.refresh_token) refreshToken = t.refresh_token;
  const stored = {
    access_token: t.access_token,
    id_token: t.id_token,
    token_type: t.token_type,
    expires_in: t.expires_in,
    scope: t.scope
  };
  sessionStorage.setItem("tokens", JSON.stringify(stored));
}

// 1. Send the browser to Okta with a PKCE challenge
async function login() {
  const ch = channelCfg();
  const m = await discovery();
  const verifier = random(48), state = random(16), nonce = random(16);
  const challenge = b64url(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(verifier)));
  sessionStorage.setItem(CHANNEL_KEY, ch.id);
  sessionStorage.setItem("pkce", JSON.stringify({ verifier, state, nonce, clientId: ch.clientId }));
  const q = new URLSearchParams({ client_id: ch.clientId, response_type: "code", redirect_uri: redirectUri,
    scope: ch.id === "mobile" ? ch.scopes : $("scopes").value, state, nonce, code_challenge: challenge, code_challenge_method: "S256" });
  location.assign(m.authorization_endpoint + "?" + q);
}

// 2. Back from Okta with ?code=...: exchange it (with the verifier) for tokens. CORS: trusted origin in Okta.
async function handleRedirect() {
  const p = new URLSearchParams(location.search);
  if (p.get("error")) { show(p.get("error") + ": " + p.get("error_description"), "bad"); history.replaceState({}, "", channelPath()); return; }
  if (!p.get("code")) return;
  const saved = JSON.parse(sessionStorage.getItem("pkce") || "{}");
  history.replaceState({}, "", channelPath());
  if (p.get("state") !== saved.state) { show("state mismatch", "bad"); return; }
  const ch = channelCfg();
  const clientId = saved.clientId || ch.clientId;
  const m = await discovery();
  const r = await fetch(m.token_endpoint, { method: "POST", headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({ grant_type: "authorization_code", client_id: clientId, redirect_uri: redirectUri,
      code: p.get("code"), code_verifier: saved.verifier }) });
  const t = await r.json();
  if (!r.ok) { show(t, "bad"); return; }
  if (decode(t.id_token).nonce !== saved.nonce) { show("nonce mismatch", "bad"); return; }
  sessionStorage.removeItem("pkce");
  persistTokens(t);
}

const tokens = () => JSON.parse(sessionStorage.getItem("tokens") || "null");

function render() {
  const t = tokens();
  $("id").textContent = t ? JSON.stringify(decode(t.id_token), null, 2) : "";
  $("at").textContent = t ? JSON.stringify(decode(t.access_token), null, 2) : "";
  if (t && $("result").textContent === "Not signed in.") {
    const msg = refreshToken
      ? "Signed in. Scopes granted: " + t.scope + ". Refresh token is in memory (not in sessionStorage)."
      : "Signed in. Scopes granted: " + t.scope + ". No refresh token in memory — sign in again with the offline_access scope to demo refresh.";
    show(msg);
  }
}

function parseWwwAuthenticate(h) {
  const out = {};
  if (!h) return out;
  for (const m of h.matchAll(/([a-zA-Z_]+)=(?:"([^"]*)"|([^\s,]+))/g)) out[m[1]] = m[2] ?? m[3];
  return out;
}

// 3. Call the API with the access token as a Bearer token.
// Always show the real HTTP status plus error / error_description from WWW-Authenticate or the body.
async function call(spec) {
  const t = tokens(); if (!t) { show("Sign in first", "bad"); return; }
  const [method, path] = spec.split(" ");
  const r = await fetch(cfg.apiBase + path, { method, headers: { Authorization: "Bearer " + t.access_token } });
  const raw = await r.text();
  let json; try { json = raw ? JSON.parse(raw) : ""; } catch { json = raw; }
  const wwwAuthenticate = r.headers.get("WWW-Authenticate");
  const parsed = parseWwwAuthenticate(wwwAuthenticate);
  const error = parsed.error || (json && json.error) || undefined;
  const error_description = parsed.error_description || (json && json.error_description) || (json && json.detail) || undefined;
  show({ request: spec, status: r.status, error, error_description, wwwAuthenticate, body: json }, r.ok ? "ok" : "bad");
}

// 4. Revoke: the API's local JWT check keeps accepting the token (until exp); introspection rejects it at once.
async function revoke() {
  const t = tokens(); if (!t) return;
  const m = await discovery();
  const r = await fetch(m.revocation_endpoint, { method: "POST", headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({ client_id: channelCfg().clientId, token: t.access_token, token_type_hint: "access_token" }) });
  show(r.ok ? "Access token revoked (HTTP " + r.status + "). Now try /api/orders (still 200) vs /api/orders/verified (401)." : "revoke failed: HTTP " + r.status, r.ok ? "ok" : "bad");
}

// 5. Refresh: grant_type=refresh_token. Okta rotates the refresh token for this SPA (rotation_type ROTATE).
async function refreshTokens() {
  if (!refreshToken) { show("No refresh token in memory. Sign in with the offline_access scope first.", "bad"); return; }
  const m = await discovery();
  const previous = refreshToken;
  const r = await fetch(m.token_endpoint, { method: "POST", headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({ grant_type: "refresh_token", client_id: channelCfg().clientId, refresh_token: refreshToken }) });
  const t = await r.json();
  if (!r.ok) { show(t, "bad"); return; }
  persistTokens(t);
  let note = "No new refresh token in the response.";
  if (t.refresh_token) {
    note = t.refresh_token !== previous
      ? "Refresh token rotated (the new one is in memory; the previous one is invalid)."
      : "A refresh token was returned and matches the previous value.";
  }
  const at = decode(t.access_token);
  show({
    note,
    access_token_exp: at.exp,
    access_token_iat: at.iat,
    access_token_exp_local: at.exp ? new Date(at.exp * 1000).toString() : undefined,
    expires_in: t.expires_in,
    scope: t.scope
  }, "ok");
  // Re-render the decoded-token panes only; do not overwrite the result box.
  const stored = tokens();
  $("id").textContent = stored ? JSON.stringify(decode(stored.id_token), null, 2) : "";
  $("at").textContent = stored ? JSON.stringify(decode(stored.access_token), null, 2) : "";
}

// 6. Revoke the refresh token, then Refresh tokens should fail with invalid_grant.
async function revokeRefresh() {
  if (!refreshToken) { show("No refresh token in memory.", "bad"); return; }
  const m = await discovery();
  const r = await fetch(m.revocation_endpoint, { method: "POST", headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({ client_id: channelCfg().clientId, token: refreshToken, token_type_hint: "refresh_token" }) });
  show(r.ok
    ? "Refresh token revoked (HTTP " + r.status + "). Click Refresh tokens: Okta should return invalid_grant. Okta may also revoke access tokens issued with that refresh token — try /api/orders/verified."
    : "revoke failed: HTTP " + r.status, r.ok ? "ok" : "bad");
}

function clearLocalSession() {
  sessionStorage.removeItem("tokens");
  sessionStorage.removeItem("pkce");
  refreshToken = null;
}

async function logout() {
  const t = tokens(); const m = await discovery();
  clearLocalSession();
  if (!t) { render(); show("Not signed in."); return; }
  location.assign(m.end_session_endpoint + "?" + new URLSearchParams({ id_token_hint: t.id_token, post_logout_redirect_uri: redirectUri }));
}

// Switch Web <-> Mobile: clear tokens and sign out so the next login uses the other client.
async function switchChannel(ev) {
  if (ev) ev.preventDefault();
  const next = channel() === "mobile" ? "web" : "mobile";
  const t = tokens();
  clearLocalSession();
  sessionStorage.setItem(CHANNEL_KEY, next);
  if (t) {
    const m = await discovery();
    location.assign(m.end_session_endpoint + "?" + new URLSearchParams({ id_token_hint: t.id_token, post_logout_redirect_uri: redirectUri }));
    return;
  }
  location.assign(next === "mobile" ? "/?client=mobile" : "/");
}

applyChannelUi();
$("login").onclick = login;
$("logout").onclick = logout;
$("revoke").onclick = revoke;
$("refresh").onclick = refreshTokens;
$("revoke-refresh").onclick = revokeRefresh;
$("switch-channel").onclick = switchChannel;
document.querySelectorAll("[data-call]").forEach((b) => (b.onclick = () => call(b.dataset.call)));
handleRedirect().then(render).catch((e) => show(String(e), "bad"));
