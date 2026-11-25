// Day 6 - Lab 6.4: idempotent bulk provisioning from CSV (Node.js 18+, no dependencies)
//   export OKTA_DOMAIN=https://{yourOktaDomain}
//   export OKTA_TOKEN=$(node ../day04-oauth-service-app/get-token.mjs)   # scopes: okta.users.manage okta.groups.manage
//   export OKTA_AUTH_SCHEME=Bearer          # or SSWS for a test API token
//   export GROUP_ID={salesGroupId}
//   export LAB_PREFIX={px}                  # shared training org: prefixes login/email (jd-asha.rao@...) and costCenter (jd-SALES)
//   node bulk-provision.mjs new-hires.csv [--activate]
import { readFile } from "node:fs/promises";

const ORG = process.env.OKTA_DOMAIN;
const AUTH = `${process.env.OKTA_AUTH_SCHEME || "Bearer"} ${process.env.OKTA_TOKEN}`;
const GROUP_ID = process.env.GROUP_ID;
const ACTIVATE = process.argv.includes("--activate");
const PREFIX = (process.env.LAB_PREFIX || "").trim();     // "" in a personal trial org
const MAX_ATTEMPTS = 5;
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

// One wrapper for every call: 429 -> wait until X-Rate-Limit-Reset (+ jitter); 5xx -> exponential backoff.
async function okta(method, path, body) {
  for (let attempt = 1; ; attempt++) {
    const res = await fetch(`${ORG}${path}`, {
      method,
      headers: { Authorization: AUTH, Accept: "application/json", "Content-Type": "application/json" },
      body: body ? JSON.stringify(body) : undefined,
    });
    if (res.status === 429 || res.status >= 500) {
      if (attempt >= MAX_ATTEMPTS) throw new Error(`${method} ${path}: gave up after ${attempt} attempts (HTTP ${res.status})`);
      let waitMs;
      const reset = Number(res.headers.get("x-rate-limit-reset"));       // UTC epoch seconds
      if (res.status === 429 && reset) waitMs = Math.max(0, reset * 1000 - Date.now());
      else waitMs = 2 ** attempt * 250;                                  // 500 ms, 1 s, 2 s, ...
      waitMs += Math.floor(Math.random() * 500);                         // jitter
      console.warn(`  HTTP ${res.status} on ${method} ${path} -> retry ${attempt} in ${waitMs} ms`);
      await sleep(waitMs);
      continue;
    }
    const text = await res.text();
    const json = text ? JSON.parse(text) : null;
    if (!res.ok) {
      const causes = (json?.errorCauses || []).map((c) => c.errorSummary).join("; ");
      const err = new Error(`${method} ${path}: HTTP ${res.status} ${json?.errorCode} ${json?.errorSummary}${causes ? ` [${causes}]` : ""} (errorId ${json?.errorId})`);
      err.status = res.status; err.body = json;
      throw err;
    }
    return json;
  }
}

function parseCsv(text) {
  const [header, ...rows] = text.trim().split(/\r?\n/);
  const cols = header.split(",").map((c) => c.trim());
  return rows.filter(Boolean).map((r) => Object.fromEntries(r.split(",").map((v, i) => [cols[i], v.trim()])));
}

// Shared org: every participant provisions the same CSV, so make logins, emails and costCenter unique per participant.
function withPrefix(p) {
  if (!PREFIX) return p;
  const pre = (v) => (v && !v.startsWith(`${PREFIX}-`) ? `${PREFIX}-${v}` : v);
  return { ...p, login: pre(p.login), email: pre(p.email), ...(p.costCenter ? { costCenter: pre(p.costCenter) } : {}) };
}

const rows = parseCsv(await readFile(process.argv.slice(2).find((a) => !a.startsWith("--")) || "new-hires.csv", "utf8")).map(withPrefix);
const summary = { created: 0, existing: 0, grouped: 0, failed: 0 };

for (const profile of rows) {
  try {
    // 1. Idempotency: look the user up by login first (GET /api/v1/users/{login}); 404 means "create".
    let user;
    try {
      user = await okta("GET", `/api/v1/users/${encodeURIComponent(profile.login)}`);
      summary.existing++;
      console.log(`= exists   ${profile.login} (${user.id}, ${user.status})`);
    } catch (e) {
      if (e.status !== 404) throw e;
      user = await okta("POST", `/api/v1/users?activate=${ACTIVATE}`, { profile });
      summary.created++;
      console.log(`+ created  ${profile.login} (${user.id}, ${user.status})`);
    }
    // 2. Group membership: PUT is idempotent, so a re-run is safe.
    if (GROUP_ID) {
      await okta("PUT", `/api/v1/groups/${GROUP_ID}/users/${user.id}`);
      summary.grouped++;
    }
  } catch (e) {
    summary.failed++;
    console.error(`! failed   ${profile.login}: ${e.message}`);
  }
}
console.log("Summary:", summary);
