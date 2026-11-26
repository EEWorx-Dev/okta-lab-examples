// Lab 4.3: create a temporary group, add a (STAGED) user, list members, remove, and delete everything.
//
// Env:
//   OKTA_DOMAIN, OKTA_API_TOKEN (or OAuth vars with okta.groups.manage + okta.users.manage)
//   PX   prefix (default wkshp). The group is "{PX}-api-group-<random>".
//
// Never activates anyone (active-user cap); the helper user is STAGED and is deleted at the end.
//
// Run: node groups.mjs
import { makeClient, explain, PX } from "./okta-client.mjs";

const client = makeClient();
const tag = Date.now().toString(36);
let groupId, userId;

try {
  const g = await client.groupApi.createGroup({
    group: { profile: { name: `${PX}-api-group-${tag}`, description: "Day 4 API lab (temporary)" } },
  });
  groupId = g.id;
  console.log(`group created  ${g.id}  ${g.profile.name}  type=${g.type}`);

  const login = `${PX}-group.member.${tag}@example.com`;
  const u = await client.userApi.createUser({ activate: false, body: { profile: { firstName: "Group", lastName: "Member", email: login, login } } });
  userId = u.id;
  console.log(`staged user    ${u.id}  ${login}  status=${u.status}`);

  await client.groupApi.assignUserToGroup({ groupId, userId });       // PUT /groups/{gid}/users/{uid} -> 204
  console.log("member added   (PUT, idempotent)");

  // Membership reads are eventually consistent: right after the PUT the list can still be empty.
  for (let attempt = 1; attempt <= 5; attempt++) {
    const members = [];
    for await (const m of await client.groupApi.listGroupUsers({ groupId })) members.push(m);
    if (members.some((m) => m.id === userId)) {
      members.forEach((m) => console.log(`  member: ${m.profile.login} (${m.status})  [attempt ${attempt}]`));
      break;
    }
    console.log(`  not listed yet (attempt ${attempt}), waiting 1 s: eventual consistency`);
    await new Promise((r) => setTimeout(r, 1000));
  }

  // q= is a prefix match on the group name
  for await (const x of await client.groupApi.listGroups({ q: `${PX}-api-group-${tag}`, limit: 5 })) console.log(`  found by q: ${x.id} ${x.profile.name}`);

  await client.groupApi.unassignUserFromGroup({ groupId, userId });   // DELETE -> 204
  console.log("member removed");
} catch (e) {
  console.error(explain(e));
  process.exitCode = 1;
} finally {
  try {
    if (userId) { await client.userApi.deactivateUser({ userId }); await client.userApi.deleteUser({ userId }); console.log("user deleted"); }
    if (groupId) { await client.groupApi.deleteGroup({ groupId }); console.log("group deleted"); }
  } catch (e) { console.error(`CLEAN-UP FAILED (user ${userId}, group ${groupId}): ` + explain(e)); process.exitCode = 1; }
}
