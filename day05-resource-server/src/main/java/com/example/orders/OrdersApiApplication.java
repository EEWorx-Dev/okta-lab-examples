package com.example.orders;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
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
@SpringBootApplication
@RestController
@EnableMethodSecurity            // turns on @PreAuthorize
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
            authorities.addAll(permissions(p.getAttribute("permissions")));            // PERM_* from custom claim
            return new DefaultOAuth2AuthenticatedPrincipal(p.getName(), p.getAttributes(), authorities);
        };
    }

    // ---- Local JWT validation: map scp -> SCOPE_*, permissions -> PERM_* ----
    static JwtAuthenticationConverter jwtConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            List<GrantedAuthority> authorities = new ArrayList<>();
            List<String> scp = jwt.getClaimAsStringList("scp");
            if (scp != null) scp.forEach(s -> authorities.add(new SimpleGrantedAuthority("SCOPE_" + s)));
            authorities.addAll(permissions(jwt.getClaim("permissions")));
            return authorities;
        });
        return converter;
    }

    static List<GrantedAuthority> permissions(Object claim) {
        List<GrantedAuthority> out = new ArrayList<>();
        if (claim instanceof Collection<?> c) c.forEach(p -> out.add(new SimpleGrantedAuthority("PERM_" + p)));
        return out;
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
        http.securityMatcher("/introspect/**")
            .authorizeHttpRequests(auth -> auth.anyRequest().hasAuthority("SCOPE_orders:read"))
            .oauth2ResourceServer(oauth2 -> oauth2.opaqueToken(o -> o.introspector(introspector)));
        return http.build();
    }

    // Example 2 (and the original Lab 5.4): local JWT validation for everything else.
    @Bean @Order(2)
    SecurityFilterChain api(HttpSecurity http, @Value("${app.cors-allowed-origins:}") String origins) throws Exception {
        cors(http, origins);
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
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
            .header("WWW-Authenticate", "Bearer error=\"invalid_token\", error_description=\"token is not active\"")
            .body(Map.of("error", "invalid_token", "detail", e.getMessage()));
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
            "caller", String.valueOf(p.getAttribute("sub")),
            "active", String.valueOf(p.getAttribute("active")),
            "permissions", String.valueOf(p.getAttribute("permissions")),
            "authorities", p.getAuthorities().stream().map(GrantedAuthority::getAuthority).sorted().toList(),
            "orders", List.of(Map.of("id", "A-1001", "total", 42.50)));
    }
}
