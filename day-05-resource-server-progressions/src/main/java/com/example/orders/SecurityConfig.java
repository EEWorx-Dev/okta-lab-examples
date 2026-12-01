package com.example.orders;

import static org.springframework.security.authorization.AuthorityAuthorizationManager.hasAuthority;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationManagers;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

/**
 * Step 05: scopes AND permissions. A call is allowed only when the client app was granted the scope (SCOPE_*)
 * and the signed-in user holds the permission (PERM_*, from the custom "permissions" claim). See OktaAuthorities.
 *
 * Step 04: scope-based URL rules (SCOPE_<scope> from the "scp" claim).
 * Step 03: OAuth 2.0 resource server; tokens validated locally (JWKS signature, iss, aud, exp).
 */
@Configuration
public class SecurityConfig {

    /** The client must have the scope AND the user must have the permission. */
    static AuthorizationManager<RequestAuthorizationContext> scopeAndPermission(String scope, String permission) {
        return AuthorizationManagers.allOf(hasAuthority("SCOPE_" + scope), hasAuthority("PERM_" + permission));
    }

    @Bean
    SecurityFilterChain api(HttpSecurity http) throws Exception {
        http
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/healthz").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/orders/**").access(scopeAndPermission("orders:read", "orders:read"))
                .requestMatchers(HttpMethod.POST, "/api/orders/**").access(scopeAndPermission("orders:create", "orders:create"))
                .requestMatchers(HttpMethod.DELETE, "/api/orders/**").access(scopeAndPermission("orders:delete", "orders:delete"))
                .requestMatchers("/api/**").authenticated()
                .anyRequest().authenticated())
            // Step 05: our own claim -> authority mapping instead of the default (scopes only)
            .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> jwt.jwtAuthenticationConverter(OktaAuthorities.jwtConverter())))
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .csrf(csrf -> csrf.disable());
        return http.build();
    }
}
