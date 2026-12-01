package com.example.orders.hooks;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Step 12: a third filter chain, checked FIRST (@Order(0)), only for /okta/** (the URLs Okta's hooks call).
 *
 * Okta does not send an OAuth access token to a hook. It sends whatever you typed as the hook's "Authentication
 * secret" in an HTTP header (usually Authorization). So the JWT chain (SecurityConfig, @Order(2)) must NOT handle
 * these URLs: it would answer 401 to every Okta call.
 *
 * <pre>
 *   @Order(0)  HooksSecurityConfig.hooks          /okta/**        Step 12: open   (Step 13: shared-secret check)
 *   @Order(1)  IntrospectionConfig.introspection  /introspect/**  Okta introspection (Day 5, Step 10)
 *   @Order(2)  SecurityConfig.api                 everything else local JWT validation (Day 5, Step 03)
 * </pre>
 *
 * WARNING (Step 12 only): anyone who knows the URL can call it. Step 13 adds the secret check.
 */
@Configuration
public class HooksSecurityConfig {

    @Bean
    @Order(0)
    SecurityFilterChain hooks(HttpSecurity http) throws Exception {
        http.securityMatcher("/okta/**")
            .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .csrf(csrf -> csrf.disable());   // Okta POSTs JSON server-to-server: no browser, no cookies, no CSRF
        return http.build();
    }
}
