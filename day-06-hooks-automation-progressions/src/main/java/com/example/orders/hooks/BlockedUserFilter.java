package com.example.orders.hooks;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Step 13b: runs right after the bearer token was validated (BearerTokenAuthenticationFilter) and answers 403 for any
 * /api/orders/** call whose user the event hook put on the blocked list - even though the token itself is still valid.
 * 403 (not 401): the token is fine, the user is no longer allowed. Created in SecurityConfig, not a @Component, so
 * Spring Boot does not also register it as a plain servlet filter.
 */
public class BlockedUserFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(BlockedUserFilter.class);
    private final BlockedUsers blocked;

    public BlockedUserFilter(BlockedUsers blocked) {
        this.blocked = blocked;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/orders");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && isBlocked(auth)) {
            log.info("refused {} {} for {}: account deactivated/suspended (token still valid)", request.getMethod(),
                request.getRequestURI(), auth.getName());
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.getWriter().write("{\"error\":\"user_blocked\",\"message\":\"This account was deactivated or suspended in Okta.\"}");
            return;
        }
        chain.doFilter(request, response);
    }

    private boolean isBlocked(Authentication auth) {
        if (blocked.isBlocked(auth.getName())) return true;   // sub = the Okta login on a custom authorization server
        if (auth instanceof JwtAuthenticationToken t) {
            Jwt jwt = t.getToken();
            for (String claim : new String[] {"preferred_username", "uid", "login"}) {
                if (blocked.isBlocked(jwt.getClaimAsString(claim))) return true;
            }
        }
        return false;
    }
}
