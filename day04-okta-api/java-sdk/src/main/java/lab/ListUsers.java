package lab;

import com.okta.sdk.resource.api.UserApi;
import com.okta.sdk.resource.client.ApiException;
import com.okta.sdk.resource.model.User;

import java.util.List;

/**
 * Lab 4.2 / 4.4: list users two ways.
 *  1) listUsers(...)       -> ONE page (List), you follow the cursor yourself
 *  2) listUsersPaged(...)  -> lazy Iterable that follows Link rel="next" for you
 *
 * Env: OKTA_DOMAIN, OKTA_API_TOKEN (or the OAuth vars, see Okta.java), PAGE_SIZE (default 2), MAX (default 10)
 * Run: mvn -q compile exec:java -Dmain=lab.ListUsers
 */
public class ListUsers {
    public static void main(String[] args) {
        UserApi userApi = new UserApi(Okta.client());
        int pageSize = Integer.parseInt(Okta.env("PAGE_SIZE", "2"));
        int max = Integer.parseInt(Okta.env("MAX", "10"));
        try {
            // 1) a single page. Parameter order: contentType, search, filter, q, after, limit, sortBy, sortOrder, fields, expand
            List<User> page = userApi.listUsers(null, null, null, null, null, pageSize, null, null, null, null);
            System.out.println("== first page only (" + page.size() + " users)");
            page.forEach(u -> System.out.printf("   %s  %-12s %s%n", u.getId(), u.getStatus(), u.getProfile().getLogin()));

            // 2) all pages, lazily (stop after MAX)
            System.out.println("== paged iterable, page size " + pageSize);
            int n = 0;
            for (User u : userApi.listUsersPaged(null, null, null, null, null, pageSize, null, null, null, null)) {
                System.out.printf("%3d %s  %-12s %s%n", ++n, u.getId(), u.getStatus(), u.getProfile().getLogin());
                if (max > 0 && n >= max) break;
            }
            System.out.printf("%n%d users shown (about %d HTTP calls)%n", n, (n + pageSize - 1) / pageSize);
        } catch (ApiException e) {
            System.err.println(Okta.explain(e));
            System.exit(1);
        }
    }
}
