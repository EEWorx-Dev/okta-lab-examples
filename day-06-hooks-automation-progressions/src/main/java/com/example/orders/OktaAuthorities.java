package com.example.orders;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;

/**
 * Step 05: turn Okta access-token claims into Spring authorities.
 *
 * <pre>
 *   scp          ["orders:read"]        -> SCOPE_orders:read    what the CLIENT APP may do (Step 04)
 *   permissions  ["orders:read","admin"] -> PERM_orders:read,
 *                                           PERM_admin           what the USER may do (from their Okta groups)
 *   groups       ["Everyone","FC Admins"] -> ROLE_EVERYONE,
 *                                           ROLE_FC_ADMINS       the user's Okta groups, for hasRole() (Step 06)
 *   customerTier "gold"                 -> TIER_gold            from the token inline hook (Step 14, enforced in Step 15)
 * </pre>
 *
 * Okta setup: each group has a string-array profile attribute "permissions" (Customers: orders:read; Sales: orders:read,
 * orders:create; FC Admins: orders:read, orders:create, orders:delete, admin), and the authorization server has two
 * access-token claims: "groups" (groups filter) and "permissions" (expression over the groups' permissions attribute).
 */
public final class OktaAuthorities {

    private OktaAuthorities() {
    }

    /** Used by SecurityConfig for every JWT, and by the tests with jwt().authorities(...). */
    public static JwtAuthenticationConverter jwtConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            Set<GrantedAuthority> out = new LinkedHashSet<>();
            out.addAll(scopes(jwt.getClaim("scp")));                 // Okta: JSON array
            out.addAll(scopes(jwt.getClaimAsString("scope")));       // other issuers: space-separated string
            out.addAll(permissions(jwt.getClaim("permissions")));
            out.addAll(roles(jwt.getClaim("groups")));
            out.addAll(tier(jwt.getClaim("customerTier")));         // Step 15: added by the token inline hook
            return new ArrayList<>(out);
        });
        // authentication.getName() stays the "sub" claim = the user's Okta login on a custom authorization server
        return converter;
    }

    /** "orders:read" -> SCOPE_orders:read. Accepts a list (scp) or a space-separated string (scope). */
    public static List<GrantedAuthority> scopes(Object claim) {
        List<GrantedAuthority> out = new ArrayList<>();
        Collection<?> items = claim instanceof String s ? List.of(s.trim().split("\\s+"))
            : claim instanceof Collection<?> c ? c : List.of();
        for (Object item : items) {
            String name = String.valueOf(item).trim();
            if (!name.isEmpty()) out.add(new SimpleGrantedAuthority(name.startsWith("SCOPE_") ? name : "SCOPE_" + name));
        }
        return out;
    }

    /** "orders:create" -> PERM_orders:create. */
    public static List<GrantedAuthority> permissions(Object claim) {
        List<GrantedAuthority> out = new ArrayList<>();
        if (claim instanceof Collection<?> c) c.forEach(p -> out.add(new SimpleGrantedAuthority("PERM_" + p)));
        return out;
    }

    /**
     * Step 15: "gold" -> TIER_gold. The claim comes from the token inline hook (Step 14). If the hook was down when
     * the token was minted, the claim is simply missing, so there is no TIER_* authority and tier checks fail closed.
     */
    public static List<GrantedAuthority> tier(Object claim) {
        String t = claim == null ? "" : String.valueOf(claim).trim().toLowerCase();
        return t.isEmpty() || !t.matches("[a-z0-9_-]+") ? List.of() : List.of(new SimpleGrantedAuthority("TIER_" + t));
    }

    /**
     * Okta group name -> ROLE_NAME: upper case, anything that is not A-Z or 0-9 becomes "_".
     * "FC Admins" -> ROLE_FC_ADMINS, "Sales" -> ROLE_SALES. hasRole('SALES') adds the ROLE_ prefix itself.
     */
    public static List<GrantedAuthority> roles(Object claim) {
        List<GrantedAuthority> out = new ArrayList<>();
        if (claim instanceof Collection<?> c) {
            c.stream()
                .map(g -> String.valueOf(g).trim().toUpperCase().replaceAll("[^A-Z0-9]+", "_").replaceAll("^_+|_+$", ""))
                .filter(g -> !g.isEmpty()).distinct()
                .forEach(g -> out.add(new SimpleGrantedAuthority("ROLE_" + g)));
        }
        return out;
    }
}
