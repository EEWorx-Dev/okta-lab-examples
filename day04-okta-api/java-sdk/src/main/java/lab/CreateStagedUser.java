package lab;

import com.okta.sdk.resource.api.UserApi;
import com.okta.sdk.resource.api.UserLifecycleApi;
import com.okta.sdk.resource.client.ApiClient;
import com.okta.sdk.resource.client.ApiException;
import com.okta.sdk.resource.model.UpdateUserRequest;
import com.okta.sdk.resource.model.User;
import com.okta.sdk.resource.model.UserProfile;
import com.okta.sdk.resource.user.UserBuilder;

/**
 * Lab 4.2: create a STAGED user (activate=false), read it by login, partial update, then clean up.
 *
 * !!! The org is at its active-user cap: this sample NEVER activates the user. Clean-up is always
 * !!! deactivate (-> DEPROVISIONED) then delete.
 *
 * Env: OKTA_DOMAIN, OKTA_API_TOKEN (or OAuth vars with okta.users.manage), PX (default wkshp), KEEP=1 to skip clean-up
 * Run: mvn -q compile exec:java -Dmain=lab.CreateStagedUser
 */
public class CreateStagedUser {
    public static void main(String[] args) {
        ApiClient client = Okta.client();
        UserApi userApi = new UserApi(client);
        UserLifecycleApi lifecycleApi = new UserLifecycleApi(client);
        String login = Okta.PX + "-java.learner." + Long.toString(System.currentTimeMillis(), 36) + "@example.com";
        String id = null;
        boolean failed = false;
        try {
            User user = UserBuilder.instance()
                    .setFirstName("Java")
                    .setLastName("Learner")
                    .setEmail(login)
                    .setLogin(login)
                    .setCostCenter("ENG")
                    .setActive(false)                    // => POST /api/v1/users?activate=false  (STAGED)
                    .buildAndCreate(userApi);
            id = user.getId();
            System.out.printf("created  %s  status=%s  %s%n", id, user.getStatus(), login);

            // The {id} path parameter also accepts the login
            System.out.println("get      by login -> " + userApi.getUser(login, null, null).getId());

            // Partial update (POST): only the attributes you send change
            UpdateUserRequest upd = new UpdateUserRequest().profile(new UserProfile().title("API lab user (Java)"));
            User updated = userApi.updateUser(id, upd, null, null);
            System.out.printf("update   title=%s firstName=%s%n", updated.getProfile().getTitle(), updated.getProfile().getFirstName());
        } catch (ApiException e) {
            System.err.println(Okta.explain(e));
            failed = true;
        } finally {
            if (id != null && !"1".equals(System.getenv("KEEP"))) {
                try {
                    lifecycleApi.deactivateUser(id, false, null);   // STAGED -> DEPROVISIONED
                    System.out.println("deactivate -> DEPROVISIONED");
                    userApi.deleteUser(id, false, null);             // permanent
                    System.out.println("delete   -> gone");
                } catch (ApiException e) {
                    System.err.println("CLEAN-UP FAILED, delete " + id + " by hand: " + Okta.explain(e));
                    failed = true;
                }
            }
        }
        System.exit(failed ? 1 : 0);
    }
}
