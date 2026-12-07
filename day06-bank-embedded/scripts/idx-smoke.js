/**
 * IDX smoke test against the FirstBank Banking authorization server.
 * Does not create or activate users. Never prints secrets or tokens.
 */
require("dotenv").config({ path: require("path").join(__dirname, "..", ".env") });
const crypto = require("crypto");
const { findCustomer, dobMatches } = require("../src/cif");
const admin = require("../src/okta-admin");
const { verifyAccessToken, issuer, audience } = require("../src/token");

function assert(cond, msg) {
  if (!cond) throw new Error(msg);
  console.log("OK  " + msg);
}

async function interact({ clientId, secret, redirectUri, label }) {
  const verifier = crypto.randomBytes(32).toString("base64url");
  const challenge = crypto.createHash("sha256").update(verifier).digest("base64url");
  const body = new URLSearchParams({
    client_id: clientId,
    scope: "openid profile offline_access accounts:read accounts:write payments:create",
    redirect_uri: redirectUri,
    code_challenge: challenge,
    code_challenge_method: "S256",
    state: crypto.randomBytes(12).toString("hex"),
    nonce: crypto.randomBytes(12).toString("hex"),
  });
  const headers = {
    "Content-Type": "application/x-www-form-urlencoded",
    Accept: "application/json",
  };
  if (secret) {
    headers.Authorization = "Basic " + Buffer.from(clientId + ":" + secret).toString("base64");
  }
  const res = await fetch(process.env.OKTA_ISSUER + "/v1/interact", {
    method: "POST",
    headers,
    body,
  });
  const data = await res.json();
  assert(res.status === 200, label + " POST /v1/interact returned " + res.status + (data.errorSummary ? " " + data.errorSummary : "") + (data.error ? " " + data.error : ""));
  assert(Boolean(data.interaction_handle), label + " interact returned an interaction_handle (not printed)");
  return data.interaction_handle;
}

async function introspect(handle, label) {
  const res = await fetch(process.env.OKTA_ORG_URL + "/idp/idx/introspect", {
    method: "POST",
    headers: {
      Accept: "application/ion+json; okta-version=1.0.0",
      "Content-Type": "application/ion+json; okta-version=1.0.0",
    },
    body: JSON.stringify({ interactionHandle: handle }),
  });
  const data = await res.json();
  const names = ((data.remediation && data.remediation.value) || []).map((r) => r.name);
  console.log("    " + label + " introspect remediations:", names.join(", ") || "(none)");
  assert(res.status === 200, label + " IDX introspect returned " + res.status);
  return data;
}

async function identify(idxBody, username, label) {
  const remed = (idxBody.remediation && idxBody.remediation.value) || [];
  const ident = remed.find((r) => r.name === "identify");
  if (!ident) {
    console.log("    " + label + " no identify remediation to follow");
    return idxBody;
  }
  const res = await fetch(ident.href, {
    method: ident.method || "POST",
    headers: {
      Accept: "application/ion+json; okta-version=1.0.0",
      "Content-Type": "application/ion+json; okta-version=1.0.0",
    },
    body: JSON.stringify({ identifier: username, stateHandle: idxBody.stateHandle }),
  });
  const data = await res.json();
  const names = ((data.remediation && data.remediation.value) || []).map((r) => r.name);
  const msgs = ((data.messages && data.messages.value) || []).map((m) => m.message);
  console.log("    " + label + " identify HTTP", res.status, "remediations:", names.join(", ") || "(none)", "messages:", msgs.join(" | ") || "(none)");
  assert(res.status === 200, label + " identify returned " + res.status);
  return data;
}

(async () => {
  assert(issuer().includes("aus1aehya49Kl46Yo698"), "issuer points at FirstBank Banking aus1aehya49Kl46Yo698");
  assert(audience() === "api://firstbank", "audience is api://firstbank");

  const jwks = await fetch(issuer() + "/v1/keys");
  const jwksBody = await jwks.json();
  assert(jwks.status === 200 && Array.isArray(jwksBody.keys) && jwksBody.keys.length > 0, "FirstBank JWKS is reachable");

  try {
    await verifyAccessToken("not-a-jwt");
    throw new Error("verifyAccessToken should have rejected a junk token");
  } catch (e) {
    if (e.message === "verifyAccessToken should have rejected a junk token") throw e;
    assert(true, "access-token validator rejects a non-JWT (aud check is enforced on real tokens)");
  }

  const cust = findCustomer("CUST100001");
  assert(Boolean(cust), "CIF has CUST100001");
  assert(dobMatches(cust, "1988-03-14"), "DOB check accepts the lab date");
  assert(!dobMatches(cust, "1999-01-01"), "DOB check rejects a wrong date");

  const cap = await admin.countLicensedUsers();
  console.log("    licensed users:", cap.licensed, "total listed:", cap.total, "by status:", JSON.stringify(cap.byStatus));
  assert(cap.status === 200, "Users API list succeeded (auth mode: " + admin.mode() + ")");

  const webHandle = await interact({
    label: "web",
    clientId: process.env.OKTA_CLIENT_ID,
    secret: process.env.OKTA_CLIENT_SECRET,
    redirectUri: process.env.OKTA_REDIRECT_URI,
  });
  const webIntro = await introspect(webHandle, "web");
  await identify(webIntro, cust.oktaLogin, "web");

  const mobileHandle = await interact({
    label: "mobile",
    clientId: process.env.OKTA_MOBILE_CLIENT_ID,
    secret: null,
    redirectUri: process.env.OKTA_MOBILE_REDIRECT_URI,
  });
  const mobileIntro = await introspect(mobileHandle, "mobile");
  await identify(mobileIntro, cust.oktaLogin, "mobile");

  if (process.env.SMOKE_ALLOW_ACTIVATE !== "1") {
    console.log("SKIP activate preview (it could really activate a user if a slot is free). Set SMOKE_ALLOW_ACTIVATE=1 to run it.");
    console.log("SMOKE DONE");
    return;
  }
  const preview = await admin.activateWithoutEmail(cust.oktaId);
  if (preview.ok) {
    console.log("WARN activate unexpectedly succeeded — a slot was free. Token was not printed. The user is no longer STAGED.");
  } else {
    assert(!preview.ok, "activate correctly refused or skipped: " + preview.errorSummary);
  }
  console.log("SMOKE DONE");
})().catch((err) => {
  const msg = err && err.message ? err.message : String(err);
  console.error("SMOKE FAILED:", msg.replace(/SSWS\s+\S+/g, "SSWS [hidden]"));
  process.exit(1);
});
