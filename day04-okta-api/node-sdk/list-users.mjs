// Lab 4.2 / 4.4 stretch: list users with the SDK's async iterator (the SDK follows Link rel="next" for you).
//
// Env:
//   OKTA_DOMAIN     https://{yourOktaDomain}
//   OKTA_API_TOKEN  SSWS token (or OKTA_CLIENT_ID + OKTA_PRIVATE_KEY_FILE + OKTA_KEY_ID for OAuth for Okta)
//   PAGE_SIZE       users per HTTP call (default 2, small on purpose so you can see paging)
//   MAX             stop after this many users (default 10; 0 = all)
//
// Run: node list-users.mjs
import { makeClient, explain } from "./okta-client.mjs";

const client = makeClient();
const limit = Number(process.env.PAGE_SIZE || 2);
const max = Number(process.env.MAX ?? 10);

try {
  // listUsers() returns a Collection; iterating it fetches page after page lazily.
  const users = await client.userApi.listUsers({ limit });
  let n = 0;
  for await (const u of users) {
    n++;
    console.log(`${String(n).padStart(3)}  ${u.id}  ${u.status.padEnd(14)} ${u.profile.login}`);
    if (max && n >= max) break;              // breaking out stops further page requests
  }
  console.log(`\n${n} users shown (page size ${limit}, so about ${Math.ceil(n / limit)} HTTP calls).`);
} catch (e) {
  console.error(explain(e));
  process.exit(1);
}
