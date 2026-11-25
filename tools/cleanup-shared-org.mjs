// Trainer tool: clean up participant objects in the shared training org after the course.
// Finds objects whose name / label / login starts with "<prefix>-" for each participant prefix, lists
// them (dry run, the default) and, with --apply, deactivates and deletes them in a safe order.
// Node.js 18+, no dependencies. Checked against a local mock and against the live shared org (Nov 23, 2026, prefix dry-).
// v1.3 adds identity providers and IdP routing rules (optional Lab 2.4): verified live on Nov 23, 2026 (prefix dry-).
//
//   export OKTA_DOMAIN=https://{sharedOrgDomain}
//   export OKTA_AUTH_SCHEME=SSWS OKTA_TOKEN={superAdminApiToken}   # or Bearer + a service-app token with the
//     scopes okta.users.manage okta.groups.manage okta.apps.manage okta.authorizationServers.manage
//     okta.policies.manage okta.networkZones.manage okta.eventHooks.manage okta.inlineHooks.manage okta.apiTokens.manage
//     okta.idps.manage (v1.3: identity providers and IdP routing rules from optional Lab 2.4)
//   node cleanup-shared-org.mjs --prefix jd --prefix ab          # dry run: list what would be removed
//   node cleanup-shared-org.mjs --prefixes-file participants.txt --apply
//
// Not covered (do these by hand): Workflows flows/folders/connections, admin role assignments, brands,
// authenticators and other org-wide settings, objects that don't follow the naming prefix.
import { readFileSync } from "node:fs";

const ORG = process.env.OKTA_DOMAIN;
const AUTH = `${process.env.OKTA_AUTH_SCHEME || "Bearer"} ${process.env.OKTA_TOKEN}`;
const args = process.argv.slice(2);
const APPLY = args.includes("--apply");
const prefixes = [];
for (let i = 0; i < args.length; i++) {
  if (args[i] === "--prefix") prefixes.push(args[++i]);
  if (args[i] === "--prefixes-file") prefixes.push(...readFileSync(args[++i], "utf8").split(/\s+/).filter(Boolean));
}
if (!ORG || !process.env.OKTA_TOKEN || prefixes.length === 0) {
  console.error("Set OKTA_DOMAIN and OKTA_TOKEN, and pass at least one --prefix or --prefixes-file."); process.exit(2);
}
if (prefixes.some((p) => !/^[a-z0-9]{2,6}$/i.test(p))) {
  console.error("Prefixes must be 2-6 letters/digits (without the trailing dash)."); process.exit(2);
}
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

async function call(method, url) {
  for (let attempt = 1; ; attempt++) {
    const res = await fetch(url.startsWith("http") ? url : ORG + url, { method, headers: { Authorization: AUTH, Accept: "application/json" } });
    if (res.status === 429 && attempt < 6) {
      const reset = Number(res.headers.get("x-rate-limit-reset"));
      const wait = (reset ? Math.max(0, reset * 1000 - Date.now()) : 2000) + Math.random() * 500;
      console.warn(`  429 on ${method} ${url}, waiting ${Math.round(wait)} ms`); await sleep(wait); continue;
    }
    if (!res.ok && res.status !== 404) {
      const t = await res.text(); throw new Error(`${method} ${url}: HTTP ${res.status} ${t.slice(0, 200)}`);
    }
    const text = await res.text();
    return { body: text ? JSON.parse(text) : null, link: res.headers.get("link") || "" };
  }
}
async function listAll(path) {                       // follows Link rel="next"
  const out = []; let url = path;
  while (url) {
    const { body, link } = await call("GET", url);
    out.push(...(Array.isArray(body) ? body : []));
    url = (link.split(",").find((l) => /rel="next"/.test(l)) || "").match(/<([^>]+)>/)?.[1];
  }
  return out;
}
const mine = (name) => prefixes.some((p) => (name || "").toLowerCase().startsWith(`${p.toLowerCase()}-`));

// IdP routing rules live in the org's single IDP_DISCOVERY policy (the policy and its default rule stay).
async function routingRules() {
  const pols = await listAll("/api/v1/policies?type=IDP_DISCOVERY");
  return (await Promise.all(pols.map(async (p) => (await listAll(`/api/v1/policies/${p.id}/rules`)).map((r) => ({ ...r, _base: `/api/v1/policies/${p.id}/rules` }))))).flat();
}

// Order matters: routing rules before the IdPs and apps they reference; hooks/apps/servers before the
// policies and groups they reference; users last but one.
const kinds = [
  { kind: "IdP routing rule", list: routingRules, name: (o) => o.name, base: (o) => o._base, deactivate: true },
  { kind: "identity provider", list: async () => (await Promise.all(prefixes.map((p) => listAll(`/api/v1/idps?q=${encodeURIComponent(p + "-")}&limit=200`)))).flat(), name: (o) => o.name, base: "/api/v1/idps", deactivate: true },
  { kind: "event hook", list: () => listAll("/api/v1/eventHooks"), name: (o) => o.name, base: "/api/v1/eventHooks", deactivate: true },
  { kind: "app", list: async () => (await Promise.all(prefixes.map((p) => listAll(`/api/v1/apps?q=${encodeURIComponent(p + "-")}&limit=200`)))).flat(), name: (o) => o.label, base: "/api/v1/apps", deactivate: true },
  { kind: "authorization server", list: async () => (await Promise.all(prefixes.map((p) => listAll(`/api/v1/authorizationServers?q=${encodeURIComponent(p + "-")}`)))).flat(), name: (o) => o.name, base: "/api/v1/authorizationServers", deactivate: true },
  { kind: "inline hook", list: () => listAll("/api/v1/inlineHooks"), name: (o) => o.name, base: "/api/v1/inlineHooks", deactivate: true },
  { kind: "policy", list: async () => (await Promise.all(["OKTA_SIGN_ON", "ACCESS_POLICY", "PASSWORD", "MFA_ENROLL"].map((t) => listAll(`/api/v1/policies?type=${t}`)))).flat(), name: (o) => o.name, base: "/api/v1/policies", deactivate: false },
  { kind: "group rule", list: () => listAll("/api/v1/groups/rules?limit=200"), name: (o) => o.name, base: "/api/v1/groups/rules", deactivate: true },
  { kind: "group", list: async () => (await Promise.all(prefixes.map((p) => listAll(`/api/v1/groups?q=${encodeURIComponent(p + "-")}&limit=200`)))).flat(), name: (o) => o.profile?.name, base: "/api/v1/groups", deactivate: false },
  { kind: "network zone", list: () => listAll("/api/v1/zones"), name: (o) => o.name, base: "/api/v1/zones", deactivate: true },
  { kind: "user", list: async () => (await Promise.all(prefixes.map((p) => listAll(`/api/v1/users?search=${encodeURIComponent(`profile.login sw "${p}-"`)}&limit=200`)))).flat(), name: (o) => o.profile?.login, base: "/api/v1/users", deactivate: true, userStatus: true },
  { kind: "API token", list: () => listAll("/api/v1/api-tokens"), name: (o) => o.name, base: "/api/v1/api-tokens", deactivate: false },
];

console.log(`${APPLY ? "APPLY" : "DRY RUN"} on ${ORG} for prefixes: ${prefixes.map((p) => p + "-").join(" ")}`);
let found = 0, removed = 0, failed = 0;
for (const k of kinds) {
  let items;
  try { items = await k.list(); } catch (e) { console.error(`! could not list ${k.kind}s: ${e.message}`); failed++; continue; }
  const seen = new Set();
  for (const o of items.filter((o) => mine(k.name(o)))) {
    if (seen.has(o.id)) continue; seen.add(o.id); found++;
    console.log(`${APPLY ? "-" : "?"} ${k.kind.padEnd(20)} ${k.name(o)}  (${o.id}${o.status ? ", " + o.status : ""})`);
    if (!APPLY) continue;
    try {
      const alreadyInactive = k.userStatus ? o.status === "DEPROVISIONED" : o.status === "INACTIVE";
      const base = typeof k.base === "function" ? k.base(o) : k.base;
      if (k.deactivate && !alreadyInactive) await call("POST", `${base}/${o.id}/lifecycle/deactivate`);
      await call("DELETE", `${base}/${o.id}`);
      removed++;
    } catch (e) { failed++; console.error(`! ${k.kind} ${k.name(o)}: ${e.message}`); }
  }
}
console.log(`Summary: found ${found}, removed ${removed}, failed ${failed}${APPLY ? "" : " (dry run: re-run with --apply to delete)"}`);
process.exit(failed ? 1 : 0);
