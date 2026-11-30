package com.example.orders.authz;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import jakarta.annotation.security.RolesAllowed;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.annotation.Secured;
import org.springframework.security.access.prepost.PostAuthorize;
import org.springframework.security.access.prepost.PostFilter;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authorization.AuthorityAuthorizationDecision;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.authorization.ExpressionAuthorizationDecision;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Day 5 authorization showcase (v1.8): the same Orders API, one endpoint per method-security style.
 *
 * <p>URL level: these paths only need a valid token ({@code anyRequest().authenticated()} in the "api"
 * filter chain), so every decision below is made by METHOD security. Authorities come from
 * {@code OrdersApiApplication.jwtConverter()}:
 * <pre>
 *   scp         -> SCOPE_orders:read ...          (what the CLIENT asked for and the policy allowed)
 *   permissions -> PERM_orders:read, PERM_admin   (what the USER may do: Okta group attribute)
 *   groups      -> ROLE_CUSTOMERS, ROLE_SALES, ROLE_FC_ADMINS ...
 * </pre>
 * No call to Okta here (local JWT only); compare /api/orders/verified for introspection.
 */
@RestController
@RequestMapping("/api/authz")
public class AuthzShowcaseController {

    private static final Logger log = LoggerFactory.getLogger(AuthzShowcaseController.class);
    private final OrderGuard orderGuard;

    public AuthzShowcaseController(OrderGuard orderGuard) { this.orderGuard = orderGuard; }

    // ---- 0. Discover: what am I, and what does each endpoint need? ----

    @GetMapping("/whoami")
    @PreAuthorize("isAuthenticated()")
    public Map<String, Object> whoami(Authentication auth) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("name", auth.getName());
        out.put("authenticationType", auth.getClass().getSimpleName());
        if (auth instanceof JwtAuthenticationToken jwt) {   // selected claims only; never echo the token itself
            Map<String, Object> claims = new LinkedHashMap<>();
            for (String c : List.of("sub", "uid", "cid", "aud", "iss", "scp", "permissions", "groups", "department")) {
                Object v = jwt.getToken().getClaims().get(c);
                if (v != null) claims.put(c, v);
            }
            out.put("claims", claims);
        }
        List<String> all = authorities(auth);
        out.put("scopes", all.stream().filter(a -> a.startsWith("SCOPE_")).toList());
        out.put("permissions", all.stream().filter(a -> a.startsWith("PERM_")).toList());
        out.put("roles", all.stream().filter(a -> a.startsWith("ROLE_")).toList());
        out.put("authorities", all);
        out.put("hint", "GET /api/authz lists every showcase endpoint and the rule it enforces.");
        return out;
    }

    @GetMapping({"", "/"})
    @PreAuthorize("isAuthenticated()")
    public Map<String, Object> catalog() {
        List<Map<String, String>> endpoints = new ArrayList<>();
        Arrays.stream(AuthzShowcaseController.class.getDeclaredMethods())
            .filter(m -> m.isAnnotationPresent(GetMapping.class) || m.isAnnotationPresent(DeleteMapping.class))
            .sorted(Comparator.comparing(Method::getName))
            .forEach(m -> {
                Map<String, String> e = new LinkedHashMap<>();
                e.put("endpoint", mapping(m));
                e.put("rule", rule(m));
                endpoints.add(e);
            });
        endpoints.sort(Comparator.comparing(e -> e.get("endpoint").replaceFirst("^\\S+ ", "")));
        return Map.of("showcase", "Day 5 method security (v1.8)", "endpoints", endpoints);
    }

    // ---- 1. Scope check: did the CLIENT ask for (and get) orders:read? ----
    @GetMapping("/scope")
    @PreAuthorize("hasAuthority('SCOPE_orders:read')")
    public Map<String, Object> scope(Authentication auth) {
        return ok("1 scope", "hasAuthority('SCOPE_orders:read')", auth);
    }

    // ---- 2. Permission check: may the USER read orders (permissions claim from the Okta group)? ----
    @GetMapping("/permission")
    @PreAuthorize("hasAuthority('PERM_orders:read')")
    public Map<String, Object> permission(Authentication auth) {
        return ok("2 permission", "hasAuthority('PERM_orders:read')", auth);
    }

    // ---- 3. Combinations ----
    @GetMapping("/any")
    @PreAuthorize("hasAnyAuthority('PERM_orders:create', 'PERM_admin')")
    public Map<String, Object> any(Authentication auth) {
        return ok("3a hasAnyAuthority", "hasAnyAuthority('PERM_orders:create', 'PERM_admin')", auth);
    }

    @GetMapping("/scope-and-permission")
    @PreAuthorize("hasAuthority('SCOPE_orders:read') and hasAuthority('PERM_orders:create')")
    public Map<String, Object> scopeAndPermission(Authentication auth) {
        return ok("3b AND", "hasAuthority('SCOPE_orders:read') and hasAuthority('PERM_orders:create')", auth);
    }

    @GetMapping("/scope-or-admin")
    @PreAuthorize("hasAuthority('SCOPE_orders:delete') or hasAuthority('PERM_admin')")
    public Map<String, Object> scopeOrAdmin(Authentication auth) {
        return ok("3c OR", "hasAuthority('SCOPE_orders:delete') or hasAuthority('PERM_admin')", auth);
    }

    // ---- 4. Roles from the groups claim ("Sales" -> ROLE_SALES, "FC Admins" -> ROLE_FC_ADMINS) ----
    @GetMapping("/role")
    @PreAuthorize("hasAnyRole('SALES', 'FC_ADMINS')")
    public Map<String, Object> role(Authentication auth) {
        return ok("4 hasAnyRole", "hasAnyRole('SALES', 'FC_ADMINS')  (ROLE_ prefix added by hasRole/hasAnyRole)", auth);
    }

    // ---- 5. Custom templated annotation ----
    @DeleteMapping("/orders/{id}")
    @RequiresPermission("orders:delete")
    public Map<String, Object> deleteOrder(@PathVariable String id, Authentication auth) {
        Map<String, Object> out = ok("5 @RequiresPermission", "@RequiresPermission(\"orders:delete\") -> hasAuthority('PERM_orders:delete')", auth);
        out.put("deleted", id + " (demo only, nothing is stored)");
        return out;
    }

    // ---- 6. Plain meta-annotation ----
    @GetMapping("/admin")
    @IsOrdersAdmin
    public Map<String, Object> admin(Authentication auth) {
        return ok("6 @IsOrdersAdmin", "@IsOrdersAdmin -> hasAuthority('SCOPE_orders:read') and hasAuthority('PERM_admin')", auth);
    }

    // ---- 7. Bean check with a method argument: ownership ----
    @GetMapping("/orders/{id}")
    @PreAuthorize("@orderGuard.canView(authentication, #id)")
    public Map<String, Object> order(@PathVariable String id, Authentication auth) {
        Map<String, Object> out = ok("7 bean @orderGuard", "@orderGuard.canView(authentication, #id)", auth);
        out.put("order", orderGuard.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "no order " + id)));
        return out;
    }

    // ---- 8. After the method runs: check / filter the RETURNED data ----
    @GetMapping("/orders/{id}/post")
    @PostAuthorize("returnObject.owner.equalsIgnoreCase(authentication.name) or hasAuthority('PERM_admin')")
    public DemoOrder orderPostAuthorize(@PathVariable String id) {
        log.info("@PostAuthorize: method body ran for {} (the check happens AFTER this line)", id);
        return orderGuard.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "no order " + id));
    }

    @GetMapping("/orders")
    @PreAuthorize("hasAuthority('PERM_orders:read')")
    @PostFilter("filterObject.owner.equalsIgnoreCase(authentication.name) or hasAuthority('PERM_admin')")
    public List<DemoOrder> ordersPostFilter() {
        return orderGuard.all();   // all 4 demo orders; @PostFilter removes the ones you may not see
    }

    // ---- 9. Older annotations, for comparison (need securedEnabled / jsr250Enabled on @EnableMethodSecurity) ----
    @GetMapping("/secured")
    @Secured("ROLE_FC_ADMINS")
    public Map<String, Object> secured(Authentication auth) {
        return ok("9a @Secured", "@Secured(\"ROLE_FC_ADMINS\")  (full authority name, no SpEL)", auth);
    }

    @GetMapping("/roles-allowed")
    @RolesAllowed("FC_ADMINS")
    public Map<String, Object> rolesAllowed(Authentication auth) {
        return ok("9b @RolesAllowed", "@RolesAllowed(\"FC_ADMINS\")  (JSR-250; ROLE_ prefix added)", auth);
    }

    // ---- Helpers ----

    private Map<String, Object> ok(String variant, String rule, Authentication auth) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("result", "allowed");
        out.put("variant", variant);
        out.put("rule", rule);
        out.put("caller", auth == null ? null : auth.getName());
        return out;
    }

    static List<String> authorities(Authentication auth) {
        if (auth == null) return List.of();
        return auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).distinct().sorted().toList();
    }

    private static final Pattern CHECK = Pattern.compile("(hasAuthority|hasAnyAuthority|hasRole|hasAnyRole)\\(([^)]*)\\)");
    private static final Pattern QUOTED = Pattern.compile("'([^']+)'");

    /** Same JSON shape as the rest of the API (error + error_description), plus the rule and what is missing. */
    @ExceptionHandler(AuthorizationDeniedException.class)
    ResponseEntity<Map<String, Object>> denied(AuthorizationDeniedException e, HttpServletRequest req) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        List<String> have = authorities(auth);
        AuthorizationResult result = e.getAuthorizationResult();

        String rule;
        Set<String> required = new LinkedHashSet<>();
        boolean anyOf;
        if (result instanceof ExpressionAuthorizationDecision ed) {
            rule = ed.getExpression().getExpressionString();
            Matcher m = CHECK.matcher(rule);
            while (m.find()) {
                boolean role = m.group(1).contains("Role");
                Matcher q = QUOTED.matcher(m.group(2));
                while (q.find()) required.add(role && !q.group(1).startsWith("ROLE_") ? "ROLE_" + q.group(1) : q.group(1));
            }
            anyOf = rule.contains(" or ") || rule.contains("hasAny");
        } else if (result instanceof AuthorityAuthorizationDecision ad) {   // @Secured, @RolesAllowed
            ad.getAuthorities().forEach(a -> required.add(a.getAuthority()));
            rule = "one of " + required;
            anyOf = true;
        } else {
            rule = String.valueOf(result);
            anyOf = false;
        }
        List<String> missing = required.stream().filter(r -> !have.contains(r)).toList();

        String reason = (String) req.getAttribute(OrderGuard.REASON_ATTR);
        String desc;
        if (reason != null) desc = reason;
        else if (missing.isEmpty()) desc = "Access denied by rule " + rule;
        else if (anyOf && missing.size() > 1) desc = "Missing authority (one of) " + String.join(" | ", missing);
        else desc = "Missing authority " + String.join(" and ", missing);
        if (rule.contains("returnObject") || rule.contains("filterObject")) desc += " (owner check on the returned order)";
        desc += ". Token authorities: [" + String.join(", ", have) + "]";

        log.info("403 authz-showcase {} {} rule=[{}] missing={}", req.getMethod(), req.getRequestURI(), rule, missing);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", "insufficient_scope");
        body.put("error_description", desc);
        body.put("rule", rule);
        body.put("missing", missing);
        body.put("yourAuthorities", have);
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
            .header("WWW-Authenticate", "Bearer error=\"insufficient_scope\", error_description=\"" + desc.replace("\"", "'") + "\"")
            .body(body);
    }

    private static String mapping(Method m) {
        GetMapping g = m.getAnnotation(GetMapping.class);
        if (g != null) return "GET /api/authz" + (g.value().length == 0 ? "" : g.value()[0]);
        DeleteMapping d = m.getAnnotation(DeleteMapping.class);
        return "DELETE /api/authz" + (d.value().length == 0 ? "" : d.value()[0]);
    }

    private static String rule(Method m) {
        List<String> parts = new ArrayList<>();
        for (Annotation a : m.getAnnotations()) {
            if (a instanceof PreAuthorize p) parts.add("@PreAuthorize(\"" + p.value() + "\")");
            else if (a instanceof PostAuthorize p) parts.add("@PostAuthorize(\"" + p.value() + "\")");
            else if (a instanceof PostFilter p) parts.add("@PostFilter(\"" + p.value() + "\")");
            else if (a instanceof Secured s) parts.add("@Secured(" + Arrays.toString(s.value()) + ")");
            else if (a instanceof RolesAllowed r) parts.add("@RolesAllowed(" + Arrays.toString(r.value()) + ")");
            else if (a instanceof RequiresPermission r) parts.add("@RequiresPermission(\"" + r.value() + "\") -> hasAuthority('PERM_" + r.value() + "')");
            else if (a instanceof IsOrdersAdmin) parts.add("@IsOrdersAdmin -> " + IsOrdersAdmin.class.getAnnotation(PreAuthorize.class).value());
        }
        return String.join(" + ", parts);
    }
}
