package com.example.orders.authz;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * Bean used from SpEL: {@code @PreAuthorize("@orderGuard.canView(authentication, #id)")}.
 * Put business rules (ownership, tenant, amount limits...) in Java where they can be unit tested,
 * instead of growing a long SpEL string.
 *
 * <p>Okta access tokens from a custom authorization server use the user's login as {@code sub}, and
 * Spring's JwtAuthenticationToken uses {@code sub} as {@code authentication.getName()}.
 */
@Component("orderGuard")
public class OrderGuard {

    /** Request attribute the showcase 403 handler reads to explain WHY a bean check said no. */
    static final String REASON_ATTR = "authz.denyReason";

    // Demo owners = trainer demo users (see AUTHZ-SHOWCASE.md). Edit to add a participant's login.
    private final Map<String, DemoOrder> orders = new LinkedHashMap<>();

    public OrderGuard() {
        add(new DemoOrder("A-1001", "elisha.ebenezer@eeworx.dev", 42.50));
        add(new DemoOrder("A-2001", "parth.dubey@firstcitizens.com", 120.00));
        add(new DemoOrder("A-3001", "Abhi.Gummaraju@firstcitizens.com", 75.25));
        add(new DemoOrder("A-3002", "Shwetha.Doddahanumaiah@firstcitizens.com", 18.00));
    }

    private void add(DemoOrder o) { orders.put(o.id(), o); }

    public Optional<DemoOrder> find(String id) { return Optional.ofNullable(orders.get(id)); }

    /** A fresh, mutable list (required by @PostFilter, which removes elements in place). */
    public List<DemoOrder> all() { return new ArrayList<>(orders.values()); }

    /** Owner of the order, or anyone with the "admin" permission (FC Admins). */
    public boolean canView(Authentication auth, String id) {
        if (auth == null) return false;
        if (isAdmin(auth)) return true;
        DemoOrder o = orders.get(id);
        if (o == null) { deny("Order " + id + " does not exist (only PERM_admin may probe unknown ids)"); return false; }
        if (o.owner().equalsIgnoreCase(auth.getName())) return true;
        deny("Order " + id + " belongs to " + o.owner() + ", not " + auth.getName() + ", and the token has no PERM_admin");
        return false;
    }

    static boolean isAdmin(Authentication auth) {
        return auth.getAuthorities().stream().anyMatch(a -> "PERM_admin".equals(a.getAuthority()));
    }

    private static void deny(String reason) {
        RequestAttributes ra = RequestContextHolder.getRequestAttributes();
        if (ra != null) ra.setAttribute(REASON_ATTR, reason, RequestAttributes.SCOPE_REQUEST);
    }
}
