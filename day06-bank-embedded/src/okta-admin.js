/**
 * Users API helpers for staged-customer activation.
 * Never logs tokens or activation tokens.
 */
const ORG = process.env.OKTA_ORG_URL || "https://trial-9871328.okta.com";

function apiToken() {
  return process.env.OKTA_API_TOKEN || "";
}

async function api(method, path, body) {
  const token = apiToken();
  if (!token) {
    const err = new Error("OKTA_API_TOKEN is not set. The register/activate path needs it.");
    err.code = "NO_API_TOKEN";
    throw err;
  }
  const headers = {
    Accept: "application/json",
    Authorization: "SSWS " + token,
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

async function countLicensedUsers() {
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
  apiToken,
  getUser,
  getUserByLogin,
  countLicensedUsers,
  activateWithoutEmail,
};
