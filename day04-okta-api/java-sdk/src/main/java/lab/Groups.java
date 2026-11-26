package lab;

import com.okta.sdk.resource.api.GroupApi;
import com.okta.sdk.resource.api.UserApi;
import com.okta.sdk.resource.api.UserLifecycleApi;
import com.okta.sdk.resource.client.ApiClient;
import com.okta.sdk.resource.client.ApiException;
import com.okta.sdk.resource.group.GroupBuilder;
import com.okta.sdk.resource.model.Group;
import com.okta.sdk.resource.model.User;
import com.okta.sdk.resource.user.UserBuilder;

/**
 * Lab 4.3: temporary group + STAGED helper user: add member, list members, find by q, remove, delete everything.
 * Never activates anyone (active-user cap).
 *
 * Env: OKTA_DOMAIN, OKTA_API_TOKEN (or OAuth vars with okta.groups.manage + okta.users.manage), PX (default wkshp)
 * Run: mvn -q compile exec:java -Dmain=lab.Groups
 */
public class Groups {
    public static void main(String[] args) throws InterruptedException {
        ApiClient client = Okta.client();
        GroupApi groupApi = new GroupApi(client);
        UserApi userApi = new UserApi(client);
        UserLifecycleApi lifecycleApi = new UserLifecycleApi(client);
        String tag = Long.toString(System.currentTimeMillis(), 36);
        String groupId = null, userId = null;
        boolean failed = false;
        try {
            Group g = GroupBuilder.instance()
                    .setName(Okta.PX + "-java-group-" + tag)
                    .setDescription("Day 4 API lab (temporary)")
                    .buildAndCreate(groupApi);
            groupId = g.getId();
            System.out.printf("group created  %s  %s  type=%s%n", groupId, g.getProfile().getName(), g.getType());

            String login = Okta.PX + "-java.member." + tag + "@example.com";
            User u = UserBuilder.instance().setFirstName("Group").setLastName("Member")
                    .setEmail(login).setLogin(login).setActive(false).buildAndCreate(userApi);
            userId = u.getId();
            System.out.printf("staged user    %s  %s  status=%s%n", userId, login, u.getStatus());

            groupApi.assignUserToGroup(groupId, userId);              // PUT -> 204, idempotent
            System.out.println("member added");

            // Membership reads are eventually consistent: retry briefly
            for (int attempt = 1; attempt <= 5; attempt++) {
                boolean found = false;
                for (User m : groupApi.listGroupUsersPaged(groupId, null, 200)) {
                    System.out.printf("  member: %s (%s)  [attempt %d]%n", m.getProfile().getLogin(), m.getStatus(), attempt);
                    found |= m.getId().equals(userId);
                }
                if (found) break;
                System.out.println("  not listed yet, waiting 1 s (eventual consistency)");
                Thread.sleep(1000);
            }

            // q = prefix match on the group name. Parameter order: search, filter, q, after, limit, expand, sortBy, sortOrder
            for (Group x : groupApi.listGroups(null, null, Okta.PX + "-java-group-" + tag, null, 5, null, null, null)) {
                System.out.println("  found by q: " + x.getId() + " " + x.getProfile().getName());
            }

            groupApi.unassignUserFromGroup(groupId, userId);          // DELETE -> 204
            System.out.println("member removed");
        } catch (ApiException e) {
            System.err.println(Okta.explain(e));
            failed = true;
        } finally {
            try {
                if (userId != null) {
                    lifecycleApi.deactivateUser(userId, false, null);
                    userApi.deleteUser(userId, false, null);
                    System.out.println("user deleted");
                }
                if (groupId != null) {
                    groupApi.deleteGroup(groupId);
                    System.out.println("group deleted");
                }
            } catch (ApiException e) {
                System.err.println("CLEAN-UP FAILED (user " + userId + ", group " + groupId + "): " + Okta.explain(e));
                failed = true;
            }
        }
        System.exit(failed ? 1 : 0);
    }
}
