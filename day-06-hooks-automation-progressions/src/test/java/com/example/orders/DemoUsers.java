package com.example.orders;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import java.util.ArrayList;
import java.util.List;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;

/**
 * Okta-style access tokens for the Day 5 demo users, mapped with the app's REAL converter (OktaAuthorities).
 * Elisha = Customers, Parth = Sales, Abhi and Shwetha = FC Admins, Vishal = no orders group.
 */
final class DemoUsers {

    private DemoUsers() {
    }

    /** The SPA asks for every orders scope, so only the user's permissions decide. */
    static final List<String> ALL_SCOPES = List.of("openid", "profile", "email", "orders:read", "orders:create", "orders:delete");

    static JwtRequestPostProcessor token(String sub, List<String> scp, List<String> permissions, List<String> groups) {
        return token(sub, scp, permissions, groups, null);
    }

    /** Step 15: the same, plus the customerTier claim the token inline hook adds (null = hook didn't run). */
    static JwtRequestPostProcessor token(String sub, List<String> scp, List<String> permissions, List<String> groups, String tier) {
        return jwt().jwt(j -> {
                if (tier != null) j.claim("customerTier", tier);
                j.claims(c -> c.remove("scope"));   // jwt() adds scope=read by default; Okta uses scp
                j.subject(sub).claim("scp", scp).claim("groups", groups);
                if (permissions != null) j.claim("permissions", permissions);
            })
            .authorities((Jwt t) -> new ArrayList<GrantedAuthority>(OktaAuthorities.jwtConverter().convert(t).getAuthorities()));
    }

    static JwtRequestPostProcessor elisha() {
        return token("elisha.ebenezer@eeworx.dev", ALL_SCOPES, List.of("orders:read"), List.of("Everyone", "Customers"));
    }

    static JwtRequestPostProcessor parth() {
        return token("parth.dubey@firstcitizens.com", ALL_SCOPES, List.of("orders:read", "orders:create"), List.of("Everyone", "Sales"));
    }

    static JwtRequestPostProcessor abhi() {
        return token("Abhi.Gummaraju@firstcitizens.com", ALL_SCOPES,
            List.of("orders:read", "orders:create", "orders:delete", "admin"), List.of("Everyone", "FC Admins"));
    }

    static JwtRequestPostProcessor shwetha() {
        return token("Shwetha.Doddahanumaiah@firstcitizens.com", ALL_SCOPES,
            List.of("orders:read", "orders:create", "orders:delete", "admin"), List.of("Everyone", "FC Admins"));
    }

    static JwtRequestPostProcessor vishal() {
        return token("vishal@example.com", ALL_SCOPES, null, List.of("Everyone"));
    }

    /** Abhi through the mobile client: Okta caps permissions to orders:read there; groups are NOT capped. */
    static JwtRequestPostProcessor abhiMobile() {
        return token("Abhi.Gummaraju@firstcitizens.com", List.of("openid", "profile", "email", "offline_access", "orders:read"),
            List.of("orders:read"), List.of("Everyone", "FC Admins"));
    }
}
