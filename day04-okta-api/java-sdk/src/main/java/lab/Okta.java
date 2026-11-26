package lab;

import com.okta.sdk.authc.credentials.TokenClientCredentials;
import com.okta.sdk.client.AuthorizationMode;
import com.okta.sdk.client.Clients;
import com.okta.sdk.resource.client.ApiClient;
import com.okta.sdk.resource.client.ApiException;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;

/**
 * Shared helper: builds the okta-sdk-java ApiClient from environment variables.
 *
 * <pre>
 *   OKTA_DOMAIN       https://{yourOktaDomain}   (org URL, no -admin)
 *   OKTA_API_TOKEN    SSWS API token (quick start). Never commit it.
 *   PX                lab prefix (default wkshp)
 *
 *   OAuth for Okta instead (recommended): set all of
 *   OKTA_CLIENT_ID, OKTA_KEY_ID, OKTA_PRIVATE_KEY_FILE (PEM), OKTA_SCOPES ("okta.users.read okta.groups.read ...")
 * </pre>
 */
public final class Okta {
    private Okta() {}

    public static final String PX = env("PX", "wkshp");

    public static ApiClient client() {
        String orgUrl = env("OKTA_DOMAIN", null);
        if (orgUrl == null) fail("Set OKTA_DOMAIN=https://{yourOktaDomain}");
        String clientId = env("OKTA_CLIENT_ID", null);
        String keyFile = env("OKTA_PRIVATE_KEY_FILE", null);

        if (clientId != null && keyFile != null) {
            // OAuth for Okta: the SDK signs a private_key_jwt assertion and gets a Bearer token from {org}/oauth2/v1/token
            return Clients.builder()
                    .setOrgUrl(orgUrl)
                    .setAuthorizationMode(AuthorizationMode.PRIVATE_KEY)
                    .setClientId(clientId)
                    .setKid(env("OKTA_KEY_ID", null))
                    .setScopes(new HashSet<>(Arrays.asList(env("OKTA_SCOPES", "okta.users.read okta.groups.read okta.logs.read").split("\\s+"))))
                    .setPrivateKey(Path.of(keyFile))
                    .build();
        }
        String token = env("OKTA_API_TOKEN", null);
        if (token == null) fail("Set OKTA_API_TOKEN (SSWS) or OKTA_CLIENT_ID + OKTA_KEY_ID + OKTA_PRIVATE_KEY_FILE");
        return Clients.builder()
                .setOrgUrl(orgUrl)
                .setClientCredentials(new TokenClientCredentials(token))   // => "Authorization: SSWS ..."
                .build();
    }

    /** Okta error bodies carry errorCode (E0000xxx), errorSummary, errorId and errorCauses. */
    public static String explain(ApiException e) {
        return "HTTP " + e.getCode() + " " + (e.getResponseBody() != null ? e.getResponseBody() : e.getMessage());
    }

    static String env(String k, String def) {
        String v = System.getenv(k);
        return v == null || v.isBlank() ? def : v;
    }

    static void fail(String msg) {
        System.err.println(msg);
        System.exit(2);
    }
}
