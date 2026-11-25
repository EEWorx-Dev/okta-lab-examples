// Day 6 - Lab 6.1: System Log API, bounded query that follows Link rel="next" (Node.js 18+)
//   export OKTA_DOMAIN=https://{yourOktaDomain}  OKTA_TOKEN=...  (scope okta.logs.read)  [OKTA_AUTH_SCHEME=SSWS]
//   node logs.mjs 'eventType eq "user.lifecycle.create"' 24      # filter, hours back
//   LAB_PREFIX=jd node logs.mjs ...   # shared org: print only events whose actor or target starts with jd-
//   (matched on alternateId and displayName: OAuth events name the client by ID in alternateId and by label in displayName)
const ORG = process.env.OKTA_DOMAIN;
const AUTH = `${process.env.OKTA_AUTH_SCHEME || "Bearer"} ${process.env.OKTA_TOKEN}`;
const filter = process.argv[2] || 'eventType eq "user.session.start"';
const hours = Number(process.argv[3] || 24);
const since = new Date(Date.now() - hours * 3600e3).toISOString();
const PREFIX = (process.env.LAB_PREFIX || "").trim().toLowerCase();
const until = new Date().toISOString();                 // bounded: since + until -> finite pages

let url = `${ORG}/api/v1/logs?` + new URLSearchParams({ since, until, filter, limit: "50", sortOrder: "ASCENDING" });
let n = 0, shown = 0;
while (url) {
  const r = await fetch(url, { headers: { Authorization: AUTH, Accept: "application/json" } });
  if (!r.ok) { console.error(r.status, await r.text()); process.exit(1); }
  for (const e of await r.json()) {
    n++;
    const ids = [e.actor, ...(e.target || [])].flatMap((o) => [o?.alternateId, o?.displayName]).map((x) => (x || "").toLowerCase());
    if (PREFIX && !ids.some((x) => x.startsWith(`${PREFIX}-`))) continue;   // someone else's event
    shown++;
    const name = (o) => (o?.alternateId && o.alternateId !== "unknown" ? o.alternateId : o?.displayName);
    console.log(`${e.published}  ${e.eventType.padEnd(32)} ${e.outcome?.result?.padEnd(8)} actor=${name(e.actor)}  target=${(e.target || []).map(name).join(", ")}${e.outcome?.reason ? `  reason=${e.outcome.reason}` : ""}`);
  }
  const m = /<([^>]+)>;\s*rel="next"/.exec(r.headers.get("link") || "");
  url = m ? m[1] : null;                                // last page of a bounded query has no next link
}
console.log(`${shown} of ${n} event(s) shown for ${filter} since ${since}${PREFIX ? ` (prefix ${PREFIX}-)` : ""}`);
