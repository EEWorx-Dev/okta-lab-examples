package com.example.orders.authz;

/** Step 08: demo data for ownership checks. {@code owner} = the Okta login, i.e. the token's "sub". */
public record DemoOrder(String id, String owner, double total) {
}
