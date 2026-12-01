package com.example.orders.hooks;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Step 13: rejects any /okta/** call whose auth header doesn't match HOOK_SECRET, before a controller runs.
 *
 * Deliberately NOT a @Component: Spring Boot registers every Filter bean for ALL URLs. This one is created inside
 * HooksSecurityConfig and added to the /okta/** chain only. The secret value is never logged.
 */
public class HookSecretFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(HookSecretFilter.class);
    private final HookSecret secret;
    private final String headerName;

    public HookSecretFilter(HookSecret secret, String headerName) {
        this.secret = secret;
        this.headerName = headerName;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        if (!secret.matches(req.getHeader(headerName))) {
            log.warn("hook call {} {} rejected: {}", req.getMethod(), req.getRequestURI(),
                secret.isConfigured() ? "wrong or missing " + headerName + " header" : "HOOK_SECRET is not set");
            res.sendError(HttpServletResponse.SC_UNAUTHORIZED);
            return;
        }
        chain.doFilter(req, res);
    }
}
