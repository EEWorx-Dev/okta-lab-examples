package com.example.orders.ops;

/**
 * Step 16: where and how to call the Okta management API. The token is only ever put in the Authorization header:
 * toString() hides it, so it can't end up in a log line by accident.
 *
 * @param domain     https://{yourOktaDomain} (no -admin), or http://localhost:9000 for ../mock-okta
 * @param token      an OAuth access token from a service app (Day 4), or an API token
 * @param authScheme "Bearer" for OAuth access tokens, "SSWS" for API tokens
 */
public record OktaApi(String domain, String token, String authScheme) {

    public OktaApi {
        domain = domain == null ? "" : domain.trim().replaceAll("/+$", "");
        authScheme = authScheme == null || authScheme.isBlank() ? "Bearer" : authScheme.trim();
    }

    public void requireConfigured() {
        if (domain.isEmpty()) throw new IllegalStateException("set OKTA_DOMAIN (https://{yourOktaDomain})");
        if (token == null || token.isBlank()) throw new IllegalStateException("set OKTA_TOKEN (and OKTA_AUTH_SCHEME=SSWS for an API token)");
    }

    public String authorizationHeader() {
        return authScheme + " " + token;
    }

    @Override
    public String toString() {
        return "OktaApi[domain=" + domain + ", authScheme=" + authScheme + ", token=" + (token == null || token.isBlank() ? "(none)" : "(set)") + "]";
    }
}
