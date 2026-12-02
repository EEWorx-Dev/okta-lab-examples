package com.example.orders.hooks;

import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;

/**
 * Step 12: a third filter chain, checked FIRST (@Order(0)), only for /okta/** (the URLs Okta's hooks call).
 *
 * Okta does not send an OAuth access token to a hook. It sends whatever you typed as the hook's "Authentication
 * secret" in an HTTP header (usually Authorization). So the JWT chain (SecurityConfig, @Order(2)) must NOT handle
 * these URLs: it would answer 401 to every Okta call.
 *
 * <pre>
 *   @Order(0)  HooksSecurityConfig.hooks          /okta/**        shared secret (HookSecretFilter, Step 13)
 *   @Order(1)  IntrospectionConfig.introspection  /introspect/**  Okta introspection (Day 5, Step 10)
 *   @Order(2)  SecurityConfig.api                 everything else local JWT validation (Day 5, Step 03)
 * </pre>
 *
 * Step 13: HookSecretFilter checks the header Okta sends (HOOK_SECRET) on every /okta/** call, the verification GET
 * included. Spring's own authorization stays permitAll: the filter is the authentication for this chain.
 */
@Configuration
@ConditionalOnWebApplication   // Step 16: ops commands (--app.mode=...) run without a web server
public class HooksSecurityConfig {

    @Bean
    @Order(0)
    SecurityFilterChain hooks(HttpSecurity http,
                              @Value("${app.hooks.secret:}") String secret,
                              @Value("${app.hooks.header:Authorization}") String header,
                              @Value("${app.hooks.log-payloads:true}") boolean logPayloads) throws Exception {
        HookSecret hookSecret = new HookSecret(secret);
        if (!hookSecret.isConfigured()) {
            LoggerFactory.getLogger(HooksSecurityConfig.class).warn("HOOK_SECRET is not set: /okta/** will answer 401");
        }
        http.securityMatcher("/okta/**")
            .addFilterBefore(new HookSecretFilter(hookSecret, header), AuthorizationFilter.class);
        if (logPayloads) {
            // wraps the request/response so both 401s and 200s are logged; secret header is masked
            http.addFilterBefore(new HookPayloadLoggingFilter(header, secret), HookSecretFilter.class);
        }
        http
            .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .csrf(csrf -> csrf.disable());   // Okta POSTs JSON server-to-server: no browser, no cookies, no CSRF
        return http.build();
    }
}
