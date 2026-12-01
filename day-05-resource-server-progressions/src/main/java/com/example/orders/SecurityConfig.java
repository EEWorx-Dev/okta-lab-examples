package com.example.orders;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Step 02: our own SecurityFilterChain. Declaring this bean switches off Spring Boot's default chain
 * (form login + HTTP Basic on every URL), so from now on WE decide what is open and what needs a login.
 */
@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain api(HttpSecurity http) throws Exception {
        http
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/healthz").permitAll()   // load balancers and probes have no credentials
                .anyRequest().authenticated())
            // Temporary: HTTP Basic with Boot's generated "user" password. Step 03 replaces it with Okta tokens.
            .httpBasic(Customizer.withDefaults())
            // An API has no browser session, so no session cookie to steal and no CSRF risk.
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .csrf(csrf -> csrf.disable());
        return http.build();
    }
}
