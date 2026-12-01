package com.example.orders.authz;

import jakarta.annotation.security.RolesAllowed;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.security.access.annotation.Secured;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Step 07: custom meta-annotations, @RequiresPermission("...") and @IsOrdersAdmin.
 * Step 06: every method-security style side by side. Each endpoint returns 200 with the rule it checked,
 * or 403 insufficient_scope when the caller's authorities don't satisfy it.
 *
 * Authorities (Step 05): SCOPE_* from scp, PERM_* from permissions, ROLE_* from groups.
 */
@RestController
@RequestMapping("/api/authz")
public class AuthzController {

    static Map<String, Object> ok(String rule, Authentication auth) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("rule", rule);
        body.put("caller", auth.getName());
        return body;
    }

    /** 1. A scope: the client app asked for and was granted orders:read. */
    @GetMapping("/scope")
    @PreAuthorize("hasAuthority('SCOPE_orders:read')")
    public Map<String, Object> scope(Authentication auth) {
        return ok("hasAuthority('SCOPE_orders:read')", auth);
    }

    /** 2. A permission: the USER's groups grant orders:read. */
    @GetMapping("/permission")
    @PreAuthorize("hasAuthority('PERM_orders:read')")
    public Map<String, Object> permission(Authentication auth) {
        return ok("hasAuthority('PERM_orders:read')", auth);
    }

    /** 3. Any of several authorities (OR over a list). Sales and FC Admins pass. */
    @GetMapping("/any")
    @PreAuthorize("hasAnyAuthority('PERM_orders:create', 'PERM_admin')")
    public Map<String, Object> any(Authentication auth) {
        return ok("hasAnyAuthority('PERM_orders:create', 'PERM_admin')", auth);
    }

    /** 4. AND: the client must have the scope AND the user the permission. */
    @GetMapping("/scope-and-permission")
    @PreAuthorize("hasAuthority('SCOPE_orders:create') and hasAuthority('PERM_orders:create')")
    public Map<String, Object> scopeAndPermission(Authentication auth) {
        return ok("hasAuthority('SCOPE_orders:create') and hasAuthority('PERM_orders:create')", auth);
    }

    /** 5. OR: either the token carries orders:delete, or the user is an admin. */
    @GetMapping("/scope-or-admin")
    @PreAuthorize("hasAuthority('SCOPE_orders:delete') or hasAuthority('PERM_admin')")
    public Map<String, Object> scopeOrAdmin(Authentication auth) {
        return ok("hasAuthority('SCOPE_orders:delete') or hasAuthority('PERM_admin')", auth);
    }

    /** 6. Roles from Okta groups. hasAnyRole adds the ROLE_ prefix: SALES -> ROLE_SALES. */
    @GetMapping("/role")
    @PreAuthorize("hasAnyRole('SALES', 'FC_ADMINS')")
    public Map<String, Object> role(Authentication auth) {
        return ok("hasAnyRole('SALES', 'FC_ADMINS')", auth);
    }

    /** 7. @Secured (securedEnabled = true): plain authority names, no SpEL, so write the full ROLE_ name. */
    @GetMapping("/secured")
    @Secured("ROLE_FC_ADMINS")
    public Map<String, Object> secured(Authentication auth) {
        return ok("@Secured(\"ROLE_FC_ADMINS\")", auth);
    }

    /** 8. @RolesAllowed (JSR-250, jsr250Enabled = true): the ROLE_ prefix is added for you. */
    @GetMapping("/roles-allowed")
    @RolesAllowed("FC_ADMINS")
    public Map<String, Object> rolesAllowed(Authentication auth) {
        return ok("@RolesAllowed(\"FC_ADMINS\")", auth);
    }

    /** 9. Templated meta-annotation: becomes hasAuthority('PERM_orders:delete'). Nothing is really deleted. */
    @DeleteMapping("/orders/{id}")
    @RequiresPermission("orders:delete")
    public Map<String, Object> deleteOrder(@PathVariable String id, Authentication auth) {
        Map<String, Object> body = ok("@RequiresPermission(\"orders:delete\")", auth);
        body.put("wouldDelete", id);
        return body;
    }

    /** 10. Plain meta-annotation: SCOPE_orders:read and PERM_admin. */
    @GetMapping("/admin")
    @IsOrdersAdmin
    public Map<String, Object> admin(Authentication auth) {
        return ok("@IsOrdersAdmin", auth);
    }
}
