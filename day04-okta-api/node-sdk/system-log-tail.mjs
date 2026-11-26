// Lab 4.6: read and "tail" the System Log.
//   Bounded query: since + until (+ filter / q), newest first.
//   Polling:       since only, sortOrder=ASCENDING; keep the last "next" link and call it again later.
//
// Env:
//   OKTA_DOMAIN, OKTA_API_TOKEN (or OAuth vars with okta.logs.read)
//   FILTER   e.g. 'eventType eq "user.lifecycle.create"'  (default: user lifecycle + group membership events)
//   Q        free-text keyword(s), e.g. your prefix
//   HOURS    look-back window (default 2)
//   FOLLOW=1 keep polling every 15 s (Ctrl+C to stop)
//
// Run: node system-log-tail.mjs        or  FOLLOW=1 Q=$PX node system-log-tail.mjs
import { makeClient, explain } from "./okta-client.mjs";

const client = makeClient();
const filter = process.env.FILTER || 'eventType sw "user.lifecycle" or eventType sw "group.user_membership"';
const since = new Date(Date.now() - Number(process.env.HOURS || 2) * 3600e3).toISOString();
const fmt = (e) => `${new Date(e.published).toISOString()}  ${e.eventType.padEnd(36)} ${e.outcome?.result?.padEnd(8) || ""} actor=${e.actor?.alternateId}  target=${(e.target || []).map((t) => t.alternateId || t.displayName).join(",")}`;

try {
  // Bounded query (since + until): newest first, max 10 shown
  console.log(`== last ${process.env.HOURS || 2}h, filter: ${filter}`);
  let n = 0;
  for await (const e of await client.systemLogApi.listLogEvents({ since, until: new Date().toISOString(), filter, q: process.env.Q, limit: 10, sortOrder: "DESCENDING" })) {
    console.log(fmt(e));
    if (++n >= 10) break;
  }
  if (!n) console.log("(no events)");

  if (process.env.FOLLOW === "1") {
    // Polling query: since without until + ASCENDING. The SDK collection keeps following rel="next";
    // for a long-running tail it's simpler to remember the newest published time and ask again.
    let cursor = new Date().toISOString();
    console.log("\n== following (Ctrl+C to stop)");
    for (;;) {
      await new Promise((r) => setTimeout(r, 15000));
      for await (const e of await client.systemLogApi.listLogEvents({ since: cursor, filter, q: process.env.Q, sortOrder: "ASCENDING", limit: 100 })) {
        console.log(fmt(e));
        cursor = new Date(new Date(e.published).getTime() + 1).toISOString();
      }
    }
  }
} catch (e) {
  console.error(explain(e));
  process.exit(1);
}
