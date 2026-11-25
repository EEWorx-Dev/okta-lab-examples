package com.example.weblogin;

import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.boot.SpringApplication;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.json.JsonParserFactory;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.core.Ordered;
import org.springframework.context.annotation.Bean;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.authority.mapping.GrantedAuthoritiesMapper;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.annotation.RegisteredOAuth2AuthorizedClient;
import org.springframework.security.oauth2.core.oidc.user.OidcUserAuthority;
import org.springframework.security.oauth2.client.oidc.web.logout.OidcClientInitiatedLogoutSuccessHandler;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

// Day 1 - Lab 1.2: browser sign-in with Authorization Code (+ PKCE) through the Okta-hosted page.
// "/" shows the ID token claims; POST /logout signs out of the app and the Okta session.
// v1.6: runs behind HTTPS (Caddy / lab tunnel) at APP_BASE_URL, e.g. https://{px}-oidc.okta-lab.eeworx.dev
@SpringBootApplication
@RestController
public class WebLoginApplication {

    public static void main(String[] args) {
        SpringApplication.run(WebLoginApplication.class, args);
    }

    @Bean
    SecurityFilterChain web(HttpSecurity http, ClientRegistrationRepository clients,
                            @Value("${app.base-url:}") String baseUrl) throws Exception {
        OidcClientInitiatedLogoutSuccessHandler okta = new OidcClientInitiatedLogoutSuccessHandler(clients);
        // must be a Sign-out redirect URI in Okta: APP_BASE_URL if set, else the (forwarded) request base URL
        okta.setPostLogoutRedirectUri(baseUrl.isBlank() ? "{baseUrl}" : baseUrl.replaceAll("/+$", ""));
        http.authorizeHttpRequests(auth -> auth
                .requestMatchers("/healthz").permitAll()
                // Custom-claims example: authorize by a permission that came from Okta (group attribute -> claim)
                .requestMatchers("/demo/admin").hasAuthority("PERM_admin")
                .requestMatchers("/demo/create-order").hasAuthority("PERM_orders:create")
                .anyRequest().authenticated())
            .oauth2Login(login -> login.userInfoEndpoint(u -> u.userAuthoritiesMapper(permissionsMapper())))
            .logout(logout -> logout.logoutSuccessHandler(okta));
        return http.build();
    }

    // Custom claims example: copy the ID token claim "app_permissions" (built in Okta from the group attribute
    // "permissions", see OIDC-custom-claims-examples.md) into Spring authorities named PERM_<permission>.
    // Okta reserves the name "permissions" for ID tokens, so the ID token claim is "app_permissions";
    // the access token (for APIs) carries it as "permissions".
    static GrantedAuthoritiesMapper permissionsMapper() {
        return (Collection<? extends GrantedAuthority> authorities) -> {
            Set<GrantedAuthority> mapped = new HashSet<>(authorities);   // keep SCOPE_* and the groups Okta mapped
            for (GrantedAuthority a : authorities) {
                if (a instanceof OidcUserAuthority oidc) {
                    List<String> perms = oidc.getIdToken().getClaimAsStringList("app_permissions");
                    if (perms != null) perms.forEach(p -> mapped.add(new SimpleGrantedAuthority("PERM_" + p)));
                }
            }
            return mapped;
        };
    }

    // v1.6: when APP_BASE_URL is set, every URL Spring builds from the request ({baseUrl}: the sign-in
    // redirect_uri, the post-logout redirect) uses that scheme and host, whatever proxy sits in front.
    @Bean
    FilterRegistrationBean<Filter> baseUrlFilter(@Value("${app.base-url:}") String baseUrl) {
        FilterRegistrationBean<Filter> reg = new FilterRegistrationBean<>((req, res, chain) -> {
            if (baseUrl.isBlank()) { chain.doFilter(req, res); return; }
            URI base = URI.create(baseUrl);
            int port = base.getPort() != -1 ? base.getPort() : ("https".equals(base.getScheme()) ? 443 : 80);
            chain.doFilter(new HttpServletRequestWrapper((HttpServletRequest) req) {
                @Override public String getScheme() { return base.getScheme(); }
                @Override public String getServerName() { return base.getHost(); }
                @Override public int getServerPort() { return port; }
                @Override public boolean isSecure() { return "https".equals(base.getScheme()); }
                @Override public StringBuffer getRequestURL() {
                    return new StringBuffer(baseUrl.replaceAll("/+$", "")).append(getRequestURI());
                }
            }, new HttpServletResponseWrapper((HttpServletResponse) res) {
                @Override public void sendRedirect(String location) throws IOException {   // keep redirects on https
                    super.sendRedirect(location.startsWith("/") ? baseUrl.replaceAll("/+$", "") + location : location);
                }
            });
        });
        reg.setOrder(Ordered.HIGHEST_PRECEDENCE + 1);   // after Spring's ForwardedHeaderFilter
        return reg;
    }

    @GetMapping("/healthz")
    public Map<String, String> health() {
        return Map.of("status", "ok", "app", "oidc-client");
    }

    @GetMapping("/")
    public Map<String, Object> home(Authentication auth, @AuthenticationPrincipal OidcUser user,
                                    @RegisteredOAuth2AuthorizedClient("okta") OAuth2AuthorizedClient client) {
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("name", String.valueOf(user.getFullName()));
        out.put("email", String.valueOf(user.getEmail()));
        out.put("issuer", user.getIssuer().toString());
        out.put("idTokenClaims", user.getIdToken().getClaims());
        // claims Spring fetched from the Okta /userinfo endpoint after the code exchange (profile, email scopes)
        out.put("userInfoClaims", user.getUserInfo() != null ? user.getUserInfo().getClaims() : Map.of());
        // The access token is meant for the API (aud api://default), not for this app. We only DECODE it here to
        // show its claims (scp, groups, permissions); the API is the one that validates it.
        out.put("accessTokenClaims", decodeJwtPayload(client.getAccessToken().getTokenValue()));
        // Spring authorities after permissionsMapper(): SCOPE_*, the groups, and PERM_* from app_permissions
        out.put("authorities", auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).sorted().toList());
        return out;
    }

    // Custom claims example: what this user may do, and two endpoints guarded by PERM_* authorities (403 if missing).
    @GetMapping("/demo")
    public Map<String, Object> demo(Authentication auth, @AuthenticationPrincipal OidcUser user) {
        List<String> perms = auth.getAuthorities().stream().map(GrantedAuthority::getAuthority)
            .filter(a -> a.startsWith("PERM_")).sorted().toList();
        return Map.of("groups", String.valueOf(user.getClaims().get("groups")),
                      "app_permissions", String.valueOf(user.getClaims().get("app_permissions")),
                      "authorities", perms,
                      "try", List.of("/demo/create-order (needs PERM_orders:create)", "/demo/admin (needs PERM_admin)"));
    }

    @GetMapping("/demo/create-order")
    public Map<String, String> createOrder(@AuthenticationPrincipal OidcUser user) {
        return Map.of("result", "allowed: " + user.getEmail() + " has orders:create");
    }

    @GetMapping("/demo/admin")
    public Map<String, String> admin(@AuthenticationPrincipal OidcUser user) {
        return Map.of("result", "allowed: " + user.getEmail() + " has admin");
    }

    // Base64url-decode the middle part of a JWT (no signature check: display only).
    static Map<String, Object> decodeJwtPayload(String jwt) {
        try {
            String[] parts = jwt.split("\\.");
            if (parts.length < 2) return Map.of("opaque", true);
            byte[] json = Base64.getUrlDecoder().decode(parts[1]);
            return JsonParserFactory.getJsonParser().parseMap(new String(json, StandardCharsets.UTF_8));
        } catch (Exception e) {
            return Map.of("error", "not a JWT: " + e.getMessage());
        }
    }
}
