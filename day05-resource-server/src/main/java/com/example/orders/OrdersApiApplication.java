package com.example.orders;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.stream.Collectors;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DefaultOAuth2AuthenticatedPrincipal;
import org.springframework.security.oauth2.core.OAuth2AuthenticatedPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.introspection.BadOpaqueTokenException;
import org.springframework.security.oauth2.server.resource.introspection.OpaqueTokenIntrospector;
import org.springframework.security.oauth2.server.resource.introspection.SpringOpaqueTokenIntrospector;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

// Day 5 - Lab 5.4: a resource server that accepts only access tokens from YOUR
// authorization server ({px}-as in the shared org, default in a trial org) that carry orders:read.
// v1.6: public HTTPS name https://{px}-api.okta-lab.eeworx.dev (Caddy / lab tunnel). CORS_ALLOWED_ORIGINS
// (comma-separated, e.g. https://{px}-spa.okta-lab.eeworx.dev) enables CORS for a browser client; empty = off.
//
// v1.7 custom-claims + introspection examples (see OIDC-custom-claims-examples.md):
//   Authorities: scp -> SCOPE_<scope>, custom claim "permissions" (from the Okta group attribute) -> PERM_<permission>
//   Example 1  /introspect/**          token checked ONLY by calling Okta /v1/introspect (revoked = 401 at once)
//   Example 2  /api/**                 local JWT check (signature, iss, aud, exp: no call to Okta) and, for the
//                                      sensitive calls (POST, DELETE, /api/orders/verified), introspection as well
//
// v1.8 authorization showcase (see AUTHZ-SHOWCASE.md, package com.example.orders.authz):
//   /api/authz/**  every @PreAuthorize style side by side; groups claim -> ROLE_<GROUP> (e.g. "FC Admins" -> ROLE_FC_ADMINS)
@SpringBootApplication
@RestController
@EnableMethodSecurity(securedEnabled = true, jsr250Enabled = true)   // @PreAuthorize/@PostAuthorize (+ @Secured, @RolesAllowed for the v1.8 showcase)
public class OrdersApiApplication {

    public static void main(String[] args) {
        SpringApplication.run(OrdersApiApplication.class, args);
    }

    // ---- Introspection client: the API's own Okta service app (client ID + secret, Basic auth) ----
    @Bean
    static OpaqueTokenIntrospector introspector(@Value("${okta.oauth2.issuer}") String issuer,
                                         @Value("${app.introspect.client-id:}") String clientId,
                                         @Value("${app.introspect.client-secret:}") String clientSecret,
                                         @Value("${okta.oauth2.audience}") String audience) {
        if (clientId.isBlank()) {   // examples 1 and 2 need INTROSPECT_CLIENT_ID/SECRET; plain JWT calls still work
            return token -> { throw new BadOpaqueTokenException("introspection not configured (INTROSPECT_CLIENT_ID)"); };
        }
        OpaqueTokenIntrospector okta = SpringOpaqueTokenIntrospector
            .withIntrospectionUri(issuer.replaceAll("/+$", "") + "/v1/introspect")
            .clientId(clientId).clientSecret(clientSecret).build();
        return token -> {
            // Okta answers {"active":false} for expired, revoked or unknown tokens -> BadOpaqueTokenException -> 401
            OAuth2AuthenticatedPrincipal p = okta.introspect(token);
            // "active" alone is not enough: the token must also be meant for THIS API
            Object aud = p.getAttribute("aud");
            if (aud == null || !String.valueOf(aud).contains(audience)) {
                throw new BadOpaqueTokenException("token audience is not " + audience);
            }
            List<GrantedAuthority> authorities = new ArrayList<>(p.getAuthorities());   // SCOPE_* from "scope"
            addScopeAuthorities(authorities, p.getAttribute("scope"));
            addScopeAuthorities(authorities, p.getAttribute("scp"));
            authorities.addAll(permissions(p.getAttribute("permissions")));            // PERM_* from custom claim
            authorities.addAll(roles(p.getAttribute("groups")));                       // ROLE_* from groups (v1.8)
            return new DefaultOAuth2AuthenticatedPrincipal(p.getName(), p.getAttributes(), authorities);
        };
    }

    // ---- Local JWT validation: map scp -> SCOPE_*, permissions -> PERM_*, groups -> ROLE_* ----
    static JwtAuthenticationConverter jwtConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            List<GrantedAuthority> authorities = new ArrayList<>();
            addScopeAuthorities(authorities, jwt.getClaim("scp"));
            addScopeAuthorities(authorities, jwt.getClaimAsString("scope"));
            authorities.addAll(permissions(jwt.getClaim("permissions")));
            authorities.addAll(roles(jwt.getClaim("groups")));   // v1.8 showcase: hasRole / @Secured / @RolesAllowed
            return authorities;
        });
        return converter;
    }

    private static final Logger log = LoggerFactory.getLogger(OrdersApiApplication.class);

    static List<GrantedAuthority> permissions(Object claim) {
        List<GrantedAuthority> out = new ArrayList<>();
        if (claim instanceof Collection<?> c) c.forEach(p -> out.add(new SimpleGrantedAuthority("PERM_" + p)));
        return out;
    }

    // v1.8: Okta group names -> ROLE_<NAME>: upper case, anything not A-Z/0-9 becomes "_".
    // "FC Admins" -> ROLE_FC_ADMINS, "Sales" -> ROLE_SALES. hasRole('FC_ADMINS') adds the ROLE_ prefix itself.
    static List<GrantedAuthority> roles(Object claim) {
        List<GrantedAuthority> out = new ArrayList<>();
        if (claim instanceof Collection<?> c) {
            c.stream().map(g -> String.valueOf(g).trim().toUpperCase().replaceAll("[^A-Z0-9]+", "_").replaceAll("^_+|_+$", ""))
                .filter(g -> !g.isEmpty()).distinct()
                .forEach(g -> out.add(new SimpleGrantedAuthority("ROLE_" + g)));
        }
        return out;
    }

    // v1.8.1: getAttribute()/getClaim() are generic (<A> A). Passed straight to String.valueOf(...), javac picks the
    // valueOf(char[]) overload and casts the value to char[] -> ClassCastException (500) for a String, Boolean or list.
    // Taking Object here pins the overload to valueOf(Object).
    static String str(Object value) {
        return String.valueOf(value);
    }

    // Okta JWTs use "scp" (array); introspection may return "scope" (space-delimited) or "scp".
    static void addScopeAuthorities(List<GrantedAuthority> out, Object scopeAttr) {
        Collection<?> items;
        if (scopeAttr instanceof String s) items = List.of(s.trim().split("\\s+"));
        else if (scopeAttr instanceof Collection<?> c) items = c;
        else return;
        var have = out.stream().map(GrantedAuthority::getAuthority).collect(Collectors.toCollection(LinkedHashSet::new));
        for (Object s : items) {
            String name = String.valueOf(s).trim();
            if (name.isEmpty()) continue;
            String a = name.startsWith("SCOPE_") ? name : "SCOPE_" + name;
            if (have.add(a)) out.add(new SimpleGrantedAuthority(a));
        }
    }

    static String authorityList(Authentication auth) {
        if (auth == null) return "";
        return auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).sorted().collect(Collectors.joining(", "));
    }

    static String inferMissingAuthority(String uri, Authentication auth) {
        var have = auth == null ? List.<String>of()
            : auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList();
        if (uri != null && uri.startsWith("/introspect") && !have.contains("SCOPE_orders:read")) return "SCOPE_orders:read";
        if (uri != null && uri.startsWith("/api/orders")) {
            if (!have.contains("SCOPE_orders:read")) return "SCOPE_orders:read";
            if (uri.contains("/verified") || uri.equals("/api/orders") || uri.equals("/api/orders/")) {
                if (!have.contains("PERM_orders:read")) return "PERM_orders:read";
            }
        }
        return null;
    }

    static void writeOAuthError(HttpServletResponse res, int status, String error, String description) throws IOException {
        res.setStatus(status);
        res.setContentType("application/json");
        res.setHeader("WWW-Authenticate",
            "Bearer error=\"" + error + "\", error_description=\"" + description.replace("\\", "\\\\").replace("\"", "'") + "\"");
        String descJson = description.replace("\\", "\\\\").replace("\"", "\\\"");
        res.getWriter().write("{\"error\":\"" + error + "\",\"error_description\":\"" + descJson + "\"}");
    }

    static void oauthErrors(HttpSecurity http) throws Exception {
        http.exceptionHandling(e -> e
            .authenticationEntryPoint((req, res, ex) -> {
                String desc = ex.getMessage() == null ? "token is not active" : ex.getMessage();
                log.info("401 {} {}", req.getMethod(), req.getRequestURI());
                writeOAuthError(res, 401, "invalid_token", desc);
            })
            .accessDeniedHandler((req, res, ex) -> {
                var auth = SecurityContextHolder.getContext().getAuthentication();
                String missing = inferMissingAuthority(req.getRequestURI(), auth);
                String authorities = authorityList(auth);
                String desc = (missing == null)
                    ? "Access denied. Token authorities: [" + authorities + "]"
                    : "Missing authority " + missing + ". Token authorities: [" + authorities + "]";
                log.info("403 {} {} missing={} authorities=[{}]", req.getMethod(), req.getRequestURI(), missing, authorities);
                writeOAuthError(res, 403, "insufficient_scope", desc);
            }));
    }

    static void cors(HttpSecurity http, String origins) throws Exception {
        if (origins.isBlank()) return;
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(List.of(origins.split("\\s*,\\s*")));
        cors.setAllowedMethods(List.of("GET", "POST", "DELETE", "OPTIONS"));
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type"));
        cors.setExposedHeaders(List.of("WWW-Authenticate"));
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", cors);
        http.cors(c -> c.configurationSource(source));
    }

    // Example 1: introspection only (opaque-token style). Every request = one call to Okta.
    @Bean @Order(1)
    SecurityFilterChain introspectionOnly(HttpSecurity http, OpaqueTokenIntrospector introspector,
                                          @Value("${app.cors-allowed-origins:}") String origins) throws Exception {
        cors(http, origins);
        oauthErrors(http);
        http.securityMatcher("/introspect/**")
            .authorizeHttpRequests(auth -> auth.anyRequest().hasAuthority("SCOPE_orders:read"))
            .oauth2ResourceServer(oauth2 -> oauth2.opaqueToken(o -> o.introspector(introspector)));
        return http.build();
    }

    // Example 2 (and the original Lab 5.4): local JWT validation for everything else.
    @Bean @Order(2)
    SecurityFilterChain api(HttpSecurity http, @Value("${app.cors-allowed-origins:}") String origins) throws Exception {
        cors(http, origins);
        oauthErrors(http);
        http.authorizeHttpRequests(auth -> auth
                .requestMatchers("/healthz").permitAll()
                .requestMatchers("/api/orders/**").hasAuthority("SCOPE_orders:read")
                .anyRequest().authenticated())
            .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> jwt.jwtAuthenticationConverter(jwtConverter())));
        return http.build();
    }

    private final OpaqueTokenIntrospector introspector;
    OrdersApiApplication(OpaqueTokenIntrospector introspector) { this.introspector = introspector; }

    // Example 2: for sensitive calls, ask Okta whether the (already signature-checked) JWT is still active.
    // A revoked token still has a valid signature until it expires; only introspection notices the revoke.
    private Map<String, Object> liveCheck(Jwt jwt) {
        introspector.introspect(jwt.getTokenValue());   // throws BadOpaqueTokenException -> 401 below
        return Map.of("introspection", "active");
    }

    @ExceptionHandler(BadOpaqueTokenException.class)
    ResponseEntity<Map<String, String>> inactive(BadOpaqueTokenException e) {
        String desc = e.getMessage() == null ? "token is not active" : e.getMessage();
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
            .header("WWW-Authenticate", "Bearer error=\"invalid_token\", error_description=\"token is not active\"")
            .body(Map.of("error", "invalid_token", "error_description", desc, "detail", desc));
    }

    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<Map<String, String>> denied(AccessDeniedException e, HttpServletRequest req) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        String authorities = authorityList(auth);
        // Method security (@PreAuthorize PERM_*) lands here; say which permission is missing.
        String missing = inferMissingAuthority(req.getRequestURI(), auth);
        if (missing == null && "POST".equals(req.getMethod()) && !authorities.contains("PERM_orders:create")) missing = "PERM_orders:create";
        if (missing == null && "DELETE".equals(req.getMethod()) && !authorities.contains("PERM_orders:delete")) missing = "PERM_orders:delete";
        if (missing == null && !authorities.contains("PERM_orders:read")) missing = "PERM_orders:read";
        String desc = (missing == null)
            ? "Access denied. Token authorities: [" + authorities + "]"
            : "Missing authority " + missing + ". Token authorities: [" + authorities + "]";
        log.info("403 method-security {} {} missing={} authorities=[{}]", req.getMethod(), req.getRequestURI(), missing, authorities);
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
            .header("WWW-Authenticate", "Bearer error=\"insufficient_scope\", error_description=\"" + desc.replace("\"", "'") + "\"")
            .body(Map.of("error", "insufficient_scope", "error_description", desc));
    }

    @GetMapping("/healthz")
    public Map<String, String> health() {
        return Map.of("status", "ok", "app", "orders-api");
    }

    // Local JWT only: still 200 after the token is revoked (until exp). Compare with /api/orders/verified.
    @GetMapping("/api/orders")
    @PreAuthorize("hasAuthority('PERM_orders:read')")
    public Map<String, Object> orders(@AuthenticationPrincipal Jwt jwt) {
        return Map.of(
            "validatedBy", "local JWT (signature, iss, aud, exp)",
            "caller", jwt.getSubject(),
            "department", String.valueOf(jwt.getClaims().get("department")),
            "scopes", String.valueOf(jwt.getClaims().get("scp")),
            "permissions", String.valueOf(jwt.getClaims().get("permissions")),
            "orders", List.of(Map.of("id", "A-1001", "total", 42.50)));
    }

    @GetMapping("/api/orders/verified")
    @PreAuthorize("hasAuthority('PERM_orders:read')")
    public Map<String, Object> ordersVerified(@AuthenticationPrincipal Jwt jwt) {
        liveCheck(jwt);
        return Map.of("validatedBy", "local JWT + Okta introspection", "caller", jwt.getSubject(),
                      "orders", List.of(Map.of("id", "A-1001", "total", 42.50)));
    }

    @PostMapping("/api/orders")
    @PreAuthorize("hasAuthority('PERM_orders:create')")
    public Map<String, Object> create(@AuthenticationPrincipal Jwt jwt) {
        liveCheck(jwt);
        return Map.of("validatedBy", "local JWT + Okta introspection", "created", "A-1002", "by", jwt.getSubject());
    }

    @DeleteMapping("/api/orders/{id}")
    @PreAuthorize("hasAuthority('PERM_orders:delete')")
    public Map<String, Object> delete(@AuthenticationPrincipal Jwt jwt, @PathVariable String id) {
        liveCheck(jwt);
        return Map.of("validatedBy", "local JWT + Okta introspection", "deleted", id, "by", jwt.getSubject());
    }

    // Example 1: the principal comes from Okta's introspection response, not from decoding the token.
    // Authorized by the filter chain (SCOPE_orders:read from the introspection "scope" field). PERM_* is added too
    // when Okta returns the custom "permissions" claim in the introspection response.
    @GetMapping("/introspect/orders")
    public Map<String, Object> introspected(@AuthenticationPrincipal OAuth2AuthenticatedPrincipal p) {
        return Map.of(
            "validatedBy", "Okta introspection only",
            "caller", str(p.getAttribute("sub")),
            "active", str(p.getAttribute("active")),
            "permissions", str(p.getAttribute("permissions")),
            "authorities", p.getAuthorities().stream().map(GrantedAuthority::getAuthority).sorted().toList(),
            "orders", List.of(Map.of("id", "A-1001", "total", 42.50)));
    }
}
