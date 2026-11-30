package com.example.orders.authz;

/** Demo data for the ownership / @PostAuthorize / @PostFilter examples. "owner" = the Okta login (token "sub"). */
public record DemoOrder(String id, String owner, double total) {
}
