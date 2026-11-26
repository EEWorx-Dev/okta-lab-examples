// Lab 4.2: create a user WITHOUT activating it (STAGED), read it, update it, then clean up.
//
// !!! SHARED/TRIAL ORG RULE: the org is at its active-user cap. This script NEVER activates the user.
// !!! It creates with activate=false (status STAGED), then deactivates (-> DEPROVISIONED) and deletes it.
//
// Env:
//   OKTA_DOMAIN, OKTA_API_TOKEN (or OAuth vars with okta.users.manage)
//   PX     prefix for the login (default wkshp) -> {PX}-api.learner.<random>@example.com
//   KEEP=1 skip the clean-up (only if your trainer says so; remember to delete it later)
//
// Run: node create-staged-then-delete.mjs
import { makeClient, explain, PX } from "./okta-client.mjs";

const client = makeClient();
const login = `${PX}-api.learner.${Date.now().toString(36)}@example.com`;
let id;

try {
  // 1) Create STAGED: activate=false. No password => no email is sent and nothing counts as an active user.
  const user = await client.userApi.createUser({
    activate: false,
    body: { profile: { firstName: "Api", lastName: "Learner", email: login, login, costCenter: "ENG" } },
  });
  id = user.id;
  console.log(`created   ${id}  status=${user.status}  login=${login}`);
  console.log(`          _links offered: ${Object.entries(user._links || {}).filter(([, v]) => v).map(([k]) => k).join(", ")}`);

  // 2) Read it back by login (URL-encoded by the SDK)
  const byLogin = await client.userApi.getUser({ userId: login });
  console.log(`get       by login -> ${byLogin.id}`);

  // 3) Partial update: POST /api/v1/users/{id} only changes the attributes you send.
  const upd = await client.userApi.updateUser({ userId: id, user: { profile: { title: "API lab user" } } });
  console.log(`update    title=${upd.profile.title}  (firstName still ${upd.profile.firstName})`);
} catch (e) {
  console.error(explain(e));
  process.exitCode = 1;
} finally {
  if (id && process.env.KEEP !== "1") {
    // 4) Clean-up is ALWAYS two steps: deactivate (-> DEPROVISIONED), then delete (permanent).
    try {
      await client.userApi.deactivateUser({ userId: id });
      console.log("deactivate -> DEPROVISIONED");
      await client.userApi.deleteUser({ userId: id });
      console.log("delete    -> gone (a GET now returns 404 E0000007)");
    } catch (e) { console.error("CLEAN-UP FAILED, delete it by hand: " + id + " " + explain(e)); process.exitCode = 1; }
  }
}
