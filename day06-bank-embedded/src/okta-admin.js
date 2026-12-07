/**
 * Users API helpers for staged-customer activation.
 * Never logs tokens or activation tokens.
 */
const crypto = require("crypto");
const fs = require("fs");
const { SignJWT } = require("jose");

const ORG = process.env.OKTA_ORG_URL || "https://trial-9871328.okta.com";
const SERVICE_SCOPES = "okta.users.read okta.users.manage";

/**
 * Machine identity for the bank back office.
 *
 * Preferred mode "service": an Okta API Services app ("FirstBank Activation Service")
 * signs a short-lived client assertion with its private key (private_key_jwt) and gets
 * an OAuth access token from the org authorization server. The app holds a custom admin
 * role limited to the FirstBank Customers group, so it can read and activate those users
 * and nothing else.
 *
 * Fallback mode "ssws": a classic API token (full rights of the admin who made it).
 * Used only when OKTA_API_TOKEN is set and the service variables are missing.
 *
 * Env:
 *   OKTA_SERVICE_CLIENT_ID        client id of the API Services app
 *   OKTA_SERVICE_PRIVATE_KEY      PEM text (literal \n allowed), or
 *   OKTA_SERVICE_PRIVATE_KEY_FILE path to the PEM file
 *   OKTA_SERVICE_KEY_ID           optional kid (default firstbank-activation-1)
 * Never logs tokens, keys or assertions.
 */

function loadPrivateKeyPem() {
  const file = process.env.OKTA_SERVICE_PRIVATE_KEY_FILE;
  if (file) {
    try {
      return fs.readFileSync(file, "utf8");
    } catch (e) {
      if (!process.env.OKTA_SERVICE_PRIVATE_KEY) {
        const err = new Error("Cannot read OKTA_SERVICE_PRIVATE_KEY_FILE (" + e.code + ").");
        err.code = "NO_SERVICE_KEY";
        throw err;
      }
    }
  }
  const pem = process.env.OKTA_SERVICE_PRIVATE_KEY || "";
  return pem.includes("\\n") ? pem.replace(/\\n/g, "\n") : pem;
}

function serviceConfigured() {
  return Boolean(
    process.env.OKTA_SERVICE_CLIENT_ID &&
      (process.env.OKTA_SERVICE_PRIVATE_KEY || process.env.OKTA_SERVICE_PRIVATE_KEY_FILE)
  );
}

/** "service", "ssws", or "none". Safe to log. */
function mode() {
  if (serviceConfigured()) return "service";
  if (process.env.OKTA_API_TOKEN) return "ssws";
  return "none";
}

/** True when the app can call the Users API in some mode. */
function enabled() {
  return mode() !== "none";
}

let loggedMode = null;
function logModeOnce() {
  const m = mode();
  if (m === loggedMode) return;
  loggedMode = m;
  if (m === "service") {
    console.log("[okta-admin] auth mode: service (OAuth client_credentials, private_key_jwt, client " + process.env.OKTA_SERVICE_CLIENT_ID + ")");
  } else if (m === "ssws") {
    console.warn("[okta-admin] auth mode: ssws (API token fallback). Prefer the FirstBank Activation Service app.");
  } else {
    console.warn("[okta-admin] auth mode: none (activation and status checks are disabled)");
  }
}

let cached = { token: null, expiresAt: 0 };
let inflight = null;

async function fetchServiceToken() {
  const clientId = process.env.OKTA_SERVICE_CLIENT_ID;
  const key = crypto.createPrivateKey(loadPrivateKeyPem());
  const tokenUrl = ORG + "/oauth2/v1/token";
  const assertion = await new SignJWT({})
    .setProtectedHeader({ alg: "RS256", kid: process.env.OKTA_SERVICE_KEY_ID || "firstbank-activation-1" })
    .setIssuer(clientId)
    .setSubject(clientId)
    .setAudience(tokenUrl)
    .setJti(crypto.randomUUID())
    .setIssuedAt()
    .setExpirationTime("5m")
    .sign(key);
  const res = await fetch(tokenUrl, {
    method: "POST",
    headers: { Accept: "application/json", "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "client_credentials",
      scope: SERVICE_SCOPES,
      client_assertion_type: "urn:ietf:params:oauth:client-assertion-type:jwt-bearer",
      client_assertion: assertion,
    }),
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok || !data.access_token) {
    const err = new Error(
      "Service token request failed: HTTP " + res.status + " " + (data.error || "") + " " + (data.error_description || "")
    );
    err.code = "SERVICE_TOKEN_FAILED";
    throw err;
  }
  // Cache until shortly before expiry.
  cached = {
    token: data.access_token,
    expiresAt: Date.now() + Math.max(30, (data.expires_in || 3600) - 60) * 1000,
  };
  return cached.token;
}

async function serviceToken() {
  if (cached.token && Date.now() < cached.expiresAt) return cached.token;
  if (!inflight) {
    inflight = fetchServiceToken().finally(() => {
      inflight = null;
    });
  }
  return inflight;
}

/** Authorization header value for the active mode, or throws NO_API_TOKEN. */
async function authHeader() {
  logModeOnce();
  const m = mode();
  if (m === "service") return "Bearer " + (await serviceToken());
  if (m === "ssws") return "SSWS " + process.env.OKTA_API_TOKEN;
  const err = new Error(
    "No Okta admin credentials. Set OKTA_SERVICE_CLIENT_ID + OKTA_SERVICE_PRIVATE_KEY(_FILE) (or OKTA_API_TOKEN as a fallback). The register/activate path needs them."
  );
  err.code = "NO_API_TOKEN";
  throw err;
}

async function api(method, path, body) {
  const headers = {
    Accept: "application/json",
    Authorization: await authHeader(),
  };
  let payload;
  if (body !== undefined) {
    headers["Content-Type"] = "application/json";
    payload = JSON.stringify(body);
  }
  const res = await fetch(ORG + path, { method, headers, body: payload });
  const text = await res.text();
  let data = null;
  if (text) {
    try {
      data = JSON.parse(text);
    } catch {
      data = { raw: text.slice(0, 400) };
    }
  }
  return { status: res.status, data };
}

async function getUser(userId) {
  return api("GET", "/api/v1/users/" + encodeURIComponent(userId));
}

async function getUserByLogin(login) {
  return api(
    "GET",
    "/api/v1/users/" + encodeURIComponent(login)
  );
}

/**
 * Org-wide licensed-user count (used for the 10-user trial cap guard).
 * Only meaningful in ssws mode. In service mode the app's custom role is scoped to the
 * FirstBank Customers group, so the list would only show those users and the count would
 * be wrong. We report licensed:null with scoped:true and let Okta enforce the cap.
 */
async function countLicensedUsers() {
  if (mode() === "service") {
    return { status: 200, licensed: null, total: null, byStatus: null, scoped: true };
  }
  const { status, data } = await api("GET", "/api/v1/users?limit=200");
  if (status !== 200 || !Array.isArray(data)) {
    return { status, licensed: null, total: null, byStatus: null };
  }
  const byStatus = {};
  for (const u of data) {
    byStatus[u.status] = (byStatus[u.status] || 0) + 1;
  }
  const licensed = data.filter(
    (u) => u.status !== "STAGED" && u.status !== "DEPROVISIONED"
  ).length;
  return { status, licensed, total: data.length, byStatus };
}

/**
 * Activate a STAGED user without sending Okta's email.
 * Returns { ok, status, activationToken, errorSummary, licensed }.
 * Does not throw on a cap error — the caller renders it.
 */
async function activateWithoutEmail(userId) {
  const cap = await countLicensedUsers();
  if (cap.licensed != null && cap.licensed >= 10) {
    return {
      ok: false,
      status: 409,
      activationToken: null,
      errorSummary:
        "No free active-user slot on this trial org (10 of 10 licensed users are already taken). The customer stays STAGED. Free a slot, or extend the trial, then try Register again.",
      licensed: cap,
      skipped: true,
    };
  }
  const { status, data } = await api(
    "POST",
    "/api/v1/users/" + encodeURIComponent(userId) + "/lifecycle/activate?sendEmail=false"
  );
  if (status >= 200 && status < 300 && data && data.activationToken) {
    return {
      ok: true,
      status,
      activationToken: data.activationToken,
      errorSummary: null,
      licensed: cap,
    };
  }
  if (status === 401 || status === 403) {
    console.warn("[okta-admin] activate refused: HTTP " + status + " " + ((data && data.errorCode) || ""));
  }
  const causes = (data && data.errorCauses) || [];
  const summary =
    (data && data.errorSummary) ||
    (causes[0] && causes[0].errorSummary) ||
    "Activation failed.";
  return {
    ok: false,
    status,
    activationToken: null,
    errorSummary: summary,
    licensed: cap,
  };
}

module.exports = {
  mode,
  logMode: logModeOnce,
  enabled,
  getUser,
  getUserByLogin,
  countLicensedUsers,
  activateWithoutEmail,
};
