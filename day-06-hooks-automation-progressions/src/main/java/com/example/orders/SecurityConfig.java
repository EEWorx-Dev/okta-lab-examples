package com.example.orders;

import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtDecoders;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.SupplierJwtDecoder;

import com.example.orders.hooks.BlockedUserFilter;
import com.example.orders.hooks.BlockedUsers;
import java.util.Arrays;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * Step 10: this JWT chain is now @Order(2); IntrospectionConfig adds an @Order(1) chain for /introspect/** only.
 *
 * Step 09: CORS for the browser SPA (CORS_ALLOWED_ORIGINS). Preflight OPTIONS requests carry no token, so CORS
 * must be answered by Spring Security BEFORE authentication: http.cors(...) does that.
 *
 * Step 06: method security. The URL rules keep the coarse check (does the CLIENT have the scope?) and the
 * per-USER permission checks moved onto the controller methods as @PreAuthorize (see OrdersController and
 * authz.AuthzController). securedEnabled / jsr250Enabled also switch on @Secured and @RolesAllowed.
 *
 * Step 05: OktaAuthorities maps scp -> SCOPE_*, permissions -> PERM_*, groups -> ROLE_*.
 * Step 04: scope-based URL rules. Step 03: OAuth 2.0 resource server (JWKS signature, iss, aud, exp).
 */
@Configuration
@ConditionalOnWebApplication   // Step 16: ops commands (--app.mode=...) run without a web server
@EnableMethodSecurity(securedEnabled = true, jsr250Enabled = true)
public class SecurityConfig {

    /**
     * Comma-separated list, e.g. CORS_ALLOWED_ORIGINS=https://{px}-spa.okta-lab.eeworx.dev,http://localhost:8085.
     * Empty (the default) = no cross-origin browser calls at all; curl and server-to-server calls don't use CORS.
     */
    @Bean
    CorsConfigurationSource corsConfigurationSource(@Value("${app.cors-allowed-origins:}") String origins) {
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(Arrays.stream(origins.split(",")).map(String::trim).filter(o -> !o.isEmpty()).toList());
        cors.setAllowedMethods(List.of("GET", "POST", "DELETE", "OPTIONS"));
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type"));
        cors.setExposedHeaders(List.of("WWW-Authenticate"));   // lets the SPA read insufficient_scope details
        cors.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", cors);
        return source;
    }

    @Bean
    @Order(2)
    SecurityFilterChain api(HttpSecurity http, BlockedUsers blocked) throws Exception {
        http
            .cors(Customizer.withDefaults())   // uses the CorsConfigurationSource bean above
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/healthz").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/orders/**").hasAuthority("SCOPE_orders:read")
                .requestMatchers(HttpMethod.POST, "/api/orders/**").hasAuthority("SCOPE_orders:create")
                .requestMatchers(HttpMethod.DELETE, "/api/orders/**").hasAuthority("SCOPE_orders:delete")
                .requestMatchers("/api/**").authenticated()   // incl. /api/authz/**: each method has its own rule
                .anyRequest().authenticated())
            .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> jwt.jwtAuthenticationConverter(OktaAuthorities.jwtConverter())))
            // Step 13b: after the token is validated, refuse users the event hook marked deactivated/suspended
            .addFilterAfter(new BlockedUserFilter(blocked), BearerTokenAuthenticationFilter.class)
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .csrf(csrf -> csrf.disable());
        return http.build();
    }

    /**
     * The JwtDecoder, declared explicitly so the app never depends on an auto-configuration condition.
     * Checks: signature against {issuer}/v1/keys, iss == issuer, exp/nbf (60 s skew), and aud contains our audience.
     * SupplierJwtDecoder: Okta's discovery document is fetched on the first token, not at startup.
     */
    @Bean
    JwtDecoder jwtDecoder(@Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri}") String issuer,
                          @Value("${spring.security.oauth2.resourceserver.jwt.audiences}") String audience) {
        return new SupplierJwtDecoder(() -> {
            NimbusJwtDecoder decoder = JwtDecoders.fromIssuerLocation(issuer);
            OAuth2TokenValidator<Jwt> audienceCheck = new JwtClaimValidator<List<String>>(
                JwtClaimNames.AUD, aud -> aud != null && aud.contains(audience));
            decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(issuer), audienceCheck));
            return decoder;
        });
    }
}
