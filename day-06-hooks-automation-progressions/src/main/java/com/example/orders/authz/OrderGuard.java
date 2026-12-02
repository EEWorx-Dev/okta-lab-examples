package com.example.orders.authz;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

/**
 * Step 08: a bean you can call from SpEL: {@code @PreAuthorize("@orderGuard.canView(authentication, #id)")}.
 * Keep business rules (ownership, tenant, amount limits...) in plain Java, where they are easy to read and to
 * unit test, instead of growing a long SpEL string.
 *
 * <p>On a custom Okta authorization server the access token's "sub" is the user's login, and Spring's
 * JwtAuthenticationToken uses "sub" as {@code authentication.getName()}.
 */
@Component("orderGuard")
public class OrderGuard {

    // Demo owners = the Day 5 demo users. Add a participant's Okta login here to try it with your own account.
    private final Map<String, DemoOrder> orders = new LinkedHashMap<>();

    public OrderGuard() {
        add(new DemoOrder("A-1001", "elisha.ebenezer@eeworx.dev", 42.50));
        add(new DemoOrder("A-2001", "parth.dubey@firstcitizens.com", 120.00));
        add(new DemoOrder("A-3001", "Abhi.Gummaraju@firstcitizens.com", 75.25));
        add(new DemoOrder("A-3002", "Shwetha.Doddahanumaiah@firstcitizens.com", 18.00));
    }

    private void add(DemoOrder o) {
        orders.put(o.id(), o);
    }

    public Optional<DemoOrder> find(String id) {
        return Optional.ofNullable(orders.get(id));
    }

    /** A fresh, mutable list: @PostFilter removes elements from it in place. */
    public List<DemoOrder> all() {
        return new ArrayList<>(orders.values());
    }

    /** The owner may view their order; anyone with the "admin" permission (FC Admins) may view any order. */
    public boolean canView(Authentication auth, String id) {
        if (auth == null) return false;
        if (isAdmin(auth)) return true;   // admins also get a clean 404 for ids that don't exist
        DemoOrder o = orders.get(id);
        return o != null && o.owner().equalsIgnoreCase(auth.getName());
    }

    static boolean isAdmin(Authentication auth) {
        return auth.getAuthorities().stream().anyMatch(a -> "PERM_admin".equals(a.getAuthority()));
    }
}
