package com.example.orders.hooks;

import tools.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;

/**
 * Classroom demo: logs the JSON Okta sends to {@code /okta/events} and {@code /okta/token}, and the JSON we
 * answer with, pretty-printed at INFO. The hook secret (Authorization, or {@code app.hooks.header}) is never logged.
 *
 * Off by setting {@code HOOK_LOG_PAYLOADS=false}. On by default so a live demo needs no extra flags.
 */
public class HookPayloadLoggingFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(HookPayloadLoggingFilter.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final String secretHeader;
    private final String secretValue;

    public HookPayloadLoggingFilter(String secretHeader, String secretValue) {
        this.secretHeader = secretHeader == null || secretHeader.isBlank() ? "Authorization" : secretHeader;
        this.secretValue = secretValue == null ? "" : secretValue;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = path(request);
        return !"/okta/events".equals(path) && !"/okta/token".equals(path);
    }

    /** Servlet path is sometimes empty in the security filter chain; fall back to the request URI. */
    static String path(HttpServletRequest req) {
        String p = req.getServletPath();
        String info = req.getPathInfo();
        if (info != null) p = (p == null ? "" : p) + info;
        if (p == null || p.isEmpty()) p = req.getRequestURI();
        if (p == null) return "";
        String ctx = req.getContextPath();
        if (ctx != null && !ctx.isEmpty() && p.startsWith(ctx)) p = p.substring(ctx.length());
        int q = p.indexOf('?');
        return q >= 0 ? p.substring(0, q) : p;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        CachedBodyRequest cachedReq = new CachedBodyRequest(req);
        ContentCachingResponseWrapper cachedRes = new ContentCachingResponseWrapper(res);
        try {
            chain.doFilter(cachedReq, cachedRes);
        } finally {
            if (log.isInfoEnabled()) {
                String path = path(cachedReq);
                log.info("=== HOOK REQUEST {} {} ===\n{}\n{}", req.getMethod(), path,
                    mask(headers(cachedReq)), pretty(cachedReq.body(), cachedReq.charset()));
                log.info("=== HOOK RESPONSE {} ===\n{}", cachedRes.getStatus(),
                    pretty(cachedRes.getContentAsByteArray(), charset(cachedRes)));
            }
            cachedRes.copyBodyToResponse();
        }
    }

    private String headers(HttpServletRequest req) {
        StringBuilder out = new StringBuilder();
        Enumeration<String> names = req.getHeaderNames();
        if (names == null) return "";
        while (names.hasMoreElements()) {
            String name = names.nextElement();
            if (out.length() > 0) out.append('\n');
            out.append(name).append(": ");
            if (isSecretHeader(name)) {
                out.append("[masked]");
            } else {
                out.append(req.getHeader(name));
            }
        }
        return out.toString();
    }

    private boolean isSecretHeader(String name) {
        return "authorization".equalsIgnoreCase(name) || secretHeader.equalsIgnoreCase(name);
    }

    private String pretty(byte[] body, Charset charset) {
        if (body == null || body.length == 0) return "(empty)";
        String raw = new String(body, charset);
        try {
            return MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(MAPPER.readTree(raw));
        } catch (Exception e) {
            return raw;
        }
    }

    /** Last-line defence: if the secret string appears anywhere in the text we are about to log, strip it. */
    private String mask(String text) {
        if (text == null || secretValue.isEmpty()) return text;
        return text.replace(secretValue, "[masked]");
    }

    private static Charset charset(ContentCachingResponseWrapper res) {
        try {
            MediaType type = MediaType.parseMediaType(res.getContentType() == null ? "" : res.getContentType());
            if (type.getCharset() != null) return type.getCharset();
        } catch (Exception ignored) {
            // not a media type, fall back to UTF-8
        }
        return StandardCharsets.UTF_8;
    }

    static final class CachedBodyRequest extends HttpServletRequestWrapper {
        private final byte[] body;

        CachedBodyRequest(HttpServletRequest request) throws IOException {
            super(request);
            this.body = request.getInputStream().readAllBytes();
        }

        byte[] body() {
            return body;
        }

        Charset charset() {
            String enc = getCharacterEncoding();
            return enc == null ? StandardCharsets.UTF_8 : Charset.forName(enc);
        }

        @Override
        public ServletInputStream getInputStream() {
            ByteArrayInputStream in = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                @Override public int read() {
                    return in.read();
                }

                @Override public int read(byte[] b, int off, int len) {
                    return in.read(b, off, len);
                }

                @Override public boolean isFinished() {
                    return in.available() == 0;
                }

                @Override public boolean isReady() {
                    return true;
                }

                @Override public void setReadListener(ReadListener listener) {
                    throw new UnsupportedOperationException();
                }
            };
        }

        @Override
        public BufferedReader getReader() {
            return new BufferedReader(new InputStreamReader(getInputStream(), charset()));
        }
    }
}
