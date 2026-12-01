package com.example.orders.ops;

import java.net.URI;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

/**
 * Step 17: calls the Okta management API and handles RATE LIMITS the way Okta asks.
 *
 * <p>Every Okta response carries three headers for the endpoint's bucket:
 * <pre>
 *   X-Rate-Limit-Limit: 600        requests allowed in the current window (per minute for most endpoints)
 *   X-Rate-Limit-Remaining: 597    left in this window
 *   X-Rate-Limit-Reset: 1764652260 when the window resets, in UTC epoch SECONDS
 * </pre>
 * <ul>
 *   <li><b>429 Too Many Requests</b>: wait until X-Rate-Limit-Reset (plus random jitter so a class of scripts
 *       doesn't retry in the same millisecond), then retry. Not a fixed sleep, not an immediate retry.</li>
 *   <li><b>5xx</b>: exponential backoff (500 ms, 1 s, 2 s, ...) plus jitter.</li>
 *   <li><b>Slow down before you hit the wall</b>: when Remaining drops to {@code lowWater}, wait for the reset first.</li>
 *   <li>Give up after {@code maxAttempts} and report the row as failed; the run goes on.</li>
 * </ul>
 * Sleeping and the clock are injected so the tests run instantly and can check every wait.
 */
public class RateLimitedOkta {

    /** Waits; Thread::sleep in real life, a recorder in tests. */
    @FunctionalInterface
    public interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    /** One finished call. {@code attempts} > 1 means it was retried. */
    public record Result(int status, Map<String, Object> body, int attempts, Integer remaining, String requestId) {
        public boolean ok() {
            return status >= 200 && status < 300;
        }

        public String str(String key) {
            Object v = body == null ? null : body.get(key);
            return v == null ? null : String.valueOf(v);
        }
    }

    private static final Logger log = LoggerFactory.getLogger(RateLimitedOkta.class);
    private static final ParameterizedTypeReference<Map<String, Object>> JSON = new ParameterizedTypeReference<>() { };
    static final long MAX_WAIT_MS = 120_000;

    private final OktaApi okta;
    private final RestClient http;
    private final Sleeper sleeper;
    private final Clock clock;
    private final int maxAttempts;
    private final int lowWater;
    private int retries;

    public RateLimitedOkta(OktaApi okta, Sleeper sleeper, Clock clock, int maxAttempts, int lowWater) {
        okta.requireConfigured();
        this.okta = okta;
        this.sleeper = sleeper;
        this.clock = clock;
        this.maxAttempts = maxAttempts;
        this.lowWater = lowWater;
        this.http = RestClient.builder()
            .defaultHeader(HttpHeaders.AUTHORIZATION, okta.authorizationHeader())
            .defaultHeader(HttpHeaders.ACCEPT, "application/json")
            .build();
    }

    public static RateLimitedOkta standard(OktaApi okta) {
        return new RateLimitedOkta(okta, Thread::sleep, Clock.systemUTC(), 5, 2);
    }

    /** Total retries so far (429 + 5xx), for the summary. */
    public int retries() {
        return retries;
    }

    public Result call(HttpMethod method, String path, Object body) {
        for (int attempt = 1; ; attempt++) {
            final int n = attempt;
            // a URI, not a String: RestClient would treat a String as a template and encode "%40" again ("%2540")
            RestClient.RequestBodySpec req = http.method(method).uri(URI.create(okta.domain() + path));
            if (body != null) req.contentType(MediaType.APPLICATION_JSON).body(body);
            Raw raw = req.exchange((rq, res) -> {
                HttpHeaders h = res.getHeaders();
                int status = res.getStatusCode().value();
                boolean json = status != 204 && MediaType.APPLICATION_JSON.isCompatibleWith(h.getContentType());
                Map<String, Object> parsed = json ? res.bodyTo(JSON) : null;
                return new Raw(new Result(status, parsed, n, longHeader(h, "X-Rate-Limit-Remaining").map(Long::intValue).orElse(null),
                    h.getFirst("X-Okta-Request-Id")), longHeader(h, "X-Rate-Limit-Reset").orElse(null));
            });
            if (shouldRetry(raw, method, path)) continue;
            return raw.result();
        }
    }

    /** A response and its X-Rate-Limit-Reset (epoch seconds, may be null). */
    private record Raw(Result result, Long resetEpochSeconds) {
    }

    /** true = we waited and the caller should try again. Also pauses BEFORE the next call when the bucket is nearly empty. */
    private boolean shouldRetry(Raw raw, HttpMethod method, String path) {
        Result r = raw.result();
        boolean retryable = r.status() == 429 || r.status() >= 500;
        if (retryable && r.attempts() < maxAttempts) {
            long waitMs = r.status() == 429 && raw.resetEpochSeconds() != null
                ? raw.resetEpochSeconds() * 1000 - clock.millis()          // until the window resets
                : 250L << r.attempts();                                     // 500, 1000, 2000, ...
            waitMs = Math.min(MAX_WAIT_MS, Math.max(0, waitMs)) + jitter();
            log.warn("HTTP {} on {} {} -> retry {} in {} ms", r.status(), method, path, r.attempts(), waitMs);
            retries++;
            pause(waitMs);
            return true;
        }
        if (!retryable && r.remaining() != null && r.remaining() <= lowWater && raw.resetEpochSeconds() != null) {
            long waitMs = Math.min(MAX_WAIT_MS, Math.max(0, raw.resetEpochSeconds() * 1000 - clock.millis())) + jitter();
            log.info("X-Rate-Limit-Remaining={} -> pausing {} ms until the window resets", r.remaining(), waitMs);
            pause(waitMs);
        }
        return false;
    }

    private void pause(long ms) {
        try {
            sleeper.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while waiting for the rate limit", e);
        }
    }

    static long jitter() {
        return ThreadLocalRandom.current().nextLong(0, 500);
    }

    static Optional<Long> longHeader(HttpHeaders h, String name) {
        List<String> v = h.get(name);
        try {
            return v == null || v.isEmpty() ? Optional.empty() : Optional.of(Long.valueOf(v.get(0).trim()));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }
}
