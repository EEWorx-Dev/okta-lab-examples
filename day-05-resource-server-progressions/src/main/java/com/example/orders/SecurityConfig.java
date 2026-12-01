package com.example.orders;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Step 06: method security. The URL rules keep the coarse check (does the CLIENT have the scope?) and the
 * per-USER permission checks moved onto the controller methods as @PreAuthorize (see OrdersController and
 * authz.AuthzController). securedEnabled / jsr250Enabled also switch on @Secured and @RolesAllowed.
 *
 * Step 05: OktaAuthorities maps scp -> SCOPE_*, permissions -> PERM_*, groups -> ROLE_*.
 * Step 04: scope-based URL rules. Step 03: OAuth 2.0 resource server (JWKS signature, iss, aud, exp).
 */
@Configuration
@EnableMethodSecurity(securedEnabled = true, jsr250Enabled = true)
public class SecurityConfig {

    @Bean
    SecurityFilterChain api(HttpSecurity http) throws Exception {
        http
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/healthz").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/orders/**").hasAuthority("SCOPE_orders:read")
                .requestMatchers(HttpMethod.POST, "/api/orders/**").hasAuthority("SCOPE_orders:create")
                .requestMatchers(HttpMethod.DELETE, "/api/orders/**").hasAuthority("SCOPE_orders:delete")
                .requestMatchers("/api/**").authenticated()   // incl. /api/authz/**: each method has its own rule
                .anyRequest().authenticated())
            .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> jwt.jwtAuthenticationConverter(OktaAuthorities.jwtConverter())))
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .csrf(csrf -> csrf.disable());
        return http.build();
    }
}
