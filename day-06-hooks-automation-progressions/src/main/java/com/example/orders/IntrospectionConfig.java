package com.example.orders;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.core.DefaultOAuth2AuthenticatedPrincipal;
import org.springframework.security.oauth2.core.OAuth2AuthenticatedPrincipal;
import org.springframework.security.oauth2.server.resource.introspection.BadOpaqueTokenException;
import org.springframework.security.oauth2.server.resource.introspection.OpaqueTokenIntrospector;
import org.springframework.security.oauth2.server.resource.introspection.SpringOpaqueTokenIntrospector;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Step 10: token introspection. Instead of checking the JWT locally, /introspect/** asks Okta on EVERY request:
 * POST {issuer}/v1/introspect with the API's own client ID + secret (HTTP Basic). Okta answers {"active":false}
 * for an expired, revoked or unknown token, so a revoke takes effect at once (a local JWT check only notices at exp).
 *
 * <pre>
 *   export INTROSPECT_CLIENT_ID=...       # an Okta app of this authorization server (e.g. the lab web client)
 *   export INTROSPECT_CLIENT_SECRET=...   # from your secret store / .env, never from git
 * </pre>
 */
@Configuration
@ConditionalOnWebApplication   // Step 16: ops commands (--app.mode=...) run without a web server
public class IntrospectionConfig {

    @Bean
    static OpaqueTokenIntrospector introspector(@Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri}") String issuer,
                                                @Value("${spring.security.oauth2.resourceserver.jwt.audiences}") String audience,
                                                @Value("${app.introspect.client-id:}") String clientId,
                                                @Value("${app.introspect.client-secret:}") String clientSecret) {
        if (clientId.isBlank()) {   // the JWT endpoints still work without it
            return token -> { throw new BadOpaqueTokenException("introspection not configured (INTROSPECT_CLIENT_ID)"); };
        }
        OpaqueTokenIntrospector okta = SpringOpaqueTokenIntrospector
            .withIntrospectionUri(issuer.replaceAll("/+$", "") + "/v1/introspect")
            .clientId(clientId).clientSecret(clientSecret).build();
        return withOktaRules(okta, audience);
    }

    /**
     * Wraps Okta's answer: "active" alone is not enough, the token must also be meant for THIS API (aud), and the
     * custom claims get the same PERM_* / ROLE_* mapping as a JWT (scope -> SCOPE_* is already done by Spring).
     */
    static OpaqueTokenIntrospector withOktaRules(OpaqueTokenIntrospector delegate, String audience) {
        return token -> {
            OAuth2AuthenticatedPrincipal p = delegate.introspect(token);   // inactive -> BadOpaqueTokenException -> 401
            Object aud = p.getAttribute("aud");
            boolean forUs = aud instanceof Collection<?> c ? c.stream().anyMatch(a -> audience.equals(String.valueOf(a)))
                : audience.equals(String.valueOf(aud));
            if (!forUs) throw new BadOpaqueTokenException("token audience is not " + audience);
            Set<GrantedAuthority> authorities = new LinkedHashSet<>(p.getAuthorities());
            authorities.addAll(OktaAuthorities.scopes(p.getAttribute("scp")));
            authorities.addAll(OktaAuthorities.permissions(p.getAttribute("permissions")));
            authorities.addAll(OktaAuthorities.roles(p.getAttribute("groups")));
            authorities.addAll(OktaAuthorities.tier(p.getAttribute("customerTier")));   // Step 15
            return new DefaultOAuth2AuthenticatedPrincipal(p.getName(), p.getAttributes(), new ArrayList<>(authorities));
        };
    }

    /** Checked BEFORE the JWT chain (@Order(1)); only for /introspect/**. */
    @Bean
    @Order(1)
    SecurityFilterChain introspectionOnly(HttpSecurity http, OpaqueTokenIntrospector introspector) throws Exception {
        http.securityMatcher("/introspect/**")
            .cors(Customizer.withDefaults())
            .authorizeHttpRequests(auth -> auth.anyRequest().hasAuthority("SCOPE_orders:read"))
            .oauth2ResourceServer(oauth2 -> oauth2.opaqueToken(o -> o.introspector(introspector)))
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .csrf(csrf -> csrf.disable());
        return http.build();
    }

    /** Helper so the tests can see which authorities a principal got. */
    static List<String> names(Collection<? extends GrantedAuthority> authorities) {
        return authorities.stream().map(GrantedAuthority::getAuthority).sorted().toList();
    }
}
