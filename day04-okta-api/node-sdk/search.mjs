// Lab 4.2: the three ways to find users: search= (SCIM-like, indexed, eventually consistent),
// filter= (small set of attributes and operators) and q= (prefix match on first/last name, email, login).
//
// Env:
//   OKTA_DOMAIN, OKTA_API_TOKEN (or OAuth vars, see okta-client.mjs)
//   PX       your prefix (default wkshp); the search below is scoped to logins that start with it
//   SEARCH   optional custom search expression, e.g. 'profile.department eq "Sales"'
//
// Run: node search.mjs
import { makeClient, explain, PX } from "./okta-client.mjs";

const client = makeClient();

async function show(title, params, max = 5) {
  console.log(`\n== ${title}\n   ${JSON.stringify(params)}`);
  try {
    let n = 0;
    for await (const u of await client.userApi.listUsers({ limit: max, ...params })) {
      console.log(`   ${u.status.padEnd(12)} ${u.profile.login}`);
      if (++n >= max) break;
    }
    if (!n) console.log("   (no matches)");
  } catch (e) { console.log("   " + explain(e)); }
}

// 1) search: any profile attribute, operators eq, sw, co (some attrs), gt/ge/lt/le, pr, and/or, sortBy.
await show("search: status ACTIVE, newest first", { search: 'status eq "ACTIVE"', sortBy: "created", sortOrder: "desc" });
await show(`search: my prefix (${PX}-)`, { search: `profile.login sw "${PX}-"` });
if (process.env.SEARCH) await show("search: custom", { search: process.env.SEARCH });

// 2) filter: only status, lastUpdated, id, profile.login, profile.email, profile.firstName, profile.lastName; eq (and gt/lt for dates).
await show("filter: status eq STAGED", { filter: 'status eq "STAGED"' });
const since = new Date(Date.now() - 30 * 864e5).toISOString().replace(/\.\d+Z$/, ".000Z");
await show("filter: updated in the last 30 days", { filter: `lastUpdated gt "${since}"` });

// 3) q: quick prefix lookup (not for big result sets; no paging guarantees beyond the first page).
await show("q: prefix 'elisha'", { q: "elisha" });

// 4) The classic mistake: an unsupported filter -> HTTP 400 E0000031 (invalid search/filter).
await show("filter with an unsupported operator (expect an error)", { filter: 'profile.department co "Sal"' });
