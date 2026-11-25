package com.example.samlsp;

import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import java.io.IOException;
import java.net.URI;
import java.util.HashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.core.Ordered;
import org.springframework.context.annotation.Bean;

// Day 1: Spring Boot SAML 2.0 service provider (companion to day01-saml-sp).
// Same public contract: ACS /saml/acs, entity ID and metadata /saml/metadata, port 8084.
// v1.6 HTTPS: set APP_BASE_URL (e.g. https://{px}-saml.okta-lab.eeworx.dev) or sit behind
// Caddy/frp which send X-Forwarded-Proto/Host (server.forward-headers-strategy=framework).
@SpringBootApplication
public class SamlSpApplication {

    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(SamlSpApplication.class);
        String base = System.getenv().getOrDefault("APP_BASE_URL", "").trim();
        // The ACS is a cross-site POST from Okta. SameSite=Lax would drop the session cookie that
        // holds InResponseTo, and SP-initiated login would fail. None+Secure is required on https.
        // On plain http://localhost the cookie stays SameSite=Lax (browsers reject None without Secure).
        if (base.startsWith("https://") || System.getenv().get("SERVER_SSL_CERTIFICATE") != null) {
            Map<String, Object> props = new HashMap<>();
            props.put("server.servlet.session.cookie.same-site", "none");
            props.put("server.servlet.session.cookie.secure", "true");
            app.setDefaultProperties(props);
        }
        app.run(args);
    }

    // When APP_BASE_URL is set, every URL Spring builds from the request ({baseUrl}: entity ID,
    // ACS, SLO, AuthnRequest AssertionConsumerServiceURL) uses that scheme and host.
    @Bean
    FilterRegistrationBean<Filter> baseUrlFilter(@Value("${app.base-url:}") String baseUrl) {
        FilterRegistrationBean<Filter> reg = new FilterRegistrationBean<>((req, res, chain) -> {
            if (baseUrl == null || baseUrl.isBlank()) {
                chain.doFilter(req, res);
                return;
            }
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
                @Override public void sendRedirect(String location) throws IOException {
                    super.sendRedirect(location.startsWith("/") ? baseUrl.replaceAll("/+$", "") + location : location);
                }
            });
        });
        reg.setOrder(Ordered.HIGHEST_PRECEDENCE + 1);   // after Spring's ForwardedHeaderFilter
        return reg;
    }
}
