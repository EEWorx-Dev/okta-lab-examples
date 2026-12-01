package com.example.orders;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Step 04: scope-based URL rules. Okta puts the granted scopes in the access token's "scp" claim, and Spring turns
 * each one into an authority named SCOPE_<scope>, e.g. SCOPE_orders:read.
 *
 * Step 03: the API is now an OAuth 2.0 resource server. Callers send {@code Authorization: Bearer <access token>}
 * from Okta; the token is validated locally (signature from the issuer's JWKS, iss, aud, exp), with no call to Okta
 * per request. HTTP Basic is gone.
 */
@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain api(HttpSecurity http) throws Exception {
        http
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/healthz").permitAll()
                // Step 04: what the CLIENT APP was allowed to ask for (scopes), checked per HTTP method
                .requestMatchers(HttpMethod.GET, "/api/orders/**").hasAuthority("SCOPE_orders:read")
                .requestMatchers(HttpMethod.POST, "/api/orders/**").hasAuthority("SCOPE_orders:create")
                .requestMatchers(HttpMethod.DELETE, "/api/orders/**").hasAuthority("SCOPE_orders:delete")
                .requestMatchers("/api/**").authenticated()   // any valid token from OUR issuer for OUR audience
                .anyRequest().authenticated())
            // JwtDecoder comes from the Okta starter (okta.oauth2.issuer + okta.oauth2.audience)
            .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()))
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .csrf(csrf -> csrf.disable());
        return http.build();
    }
}
