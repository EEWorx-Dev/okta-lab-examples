package com.example.orders.ops;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Step 17: bulk provisioning against a fake Okta that keeps users in memory, pages nothing, and can answer 429
 * (with X-Rate-Limit-Reset), 5xx or a validation error. Sleeping is recorded, not done, so the tests are instant.
 */
class BulkProvisionerTest {

    static final Instant NOW = Instant.parse("2026-12-02T06:00:00Z");
    static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    final FakeOkta okta = new FakeOkta();
    final Map<String, String> users = new ConcurrentHashMap<>();   // login -> id
    final List<Long> sleeps = new ArrayList<>();
    final AtomicInteger calls = new AtomicInteger();
    final ByteArrayOutputStream console = new ByteArrayOutputStream();
    int every429 = 0;          // 0 = never
    int remaining = 100;
    @TempDir Path tmp;

    @AfterEach
    void stop() {
        okta.close();
    }

    Map<String, List<String>> rateHeaders() {
        return Map.of("X-Rate-Limit-Limit", List.of("600"), "X-Rate-Limit-Remaining", List.of(String.valueOf(remaining)),
            "X-Rate-Limit-Reset", List.of(String.valueOf(NOW.getEpochSecond() + 3)), "X-Okta-Request-Id", List.of("req" + calls.get()));
    }

    FakeOkta.Response limited(java.util.function.Supplier<FakeOkta.Response> real) {
        if (every429 > 0 && calls.incrementAndGet() % every429 == 0) {
            return new FakeOkta.Response(429, "{\"errorCode\":\"E0000047\",\"errorSummary\":\"API call exceeded rate limit due to too many requests.\"}", rateHeaders());
        }
        if (every429 == 0) calls.incrementAndGet();
        FakeOkta.Response r = real.get();
        return new FakeOkta.Response(r.status(), r.body(), rateHeaders());
    }

    void fakeUsersApi() {
        okta.on("GET /api/v1/users/", r -> limited(() -> {
            String login = r.path().substring("/api/v1/users/".length());   // the server decodes %40 once, like Okta
            String id = users.get(login);
            return id == null
                ? FakeOkta.Response.json(404, "{\"errorCode\":\"E0000007\",\"errorSummary\":\"Not found: Resource not found: " + login + " (User)\",\"errorId\":\"oaeNF\"}")
                : FakeOkta.Response.json(200, "{\"id\":\"" + id + "\",\"status\":\"STAGED\",\"profile\":{\"login\":\"" + login + "\"}}");
        }));
        okta.on("POST /api/v1/users", r -> limited(() -> {
            if (r.body().contains("\"email\":\"not-an-email\"")) {
                return FakeOkta.Response.json(400, "{\"errorCode\":\"E0000001\",\"errorSummary\":\"Api validation failed: email\","
                    + "\"errorId\":\"oaeBAD\",\"errorCauses\":[{\"errorSummary\":\"email: Does not match required pattern\"}]}");
            }
            String login = r.body().replaceAll(".*\"login\":\"([^\"]+)\".*", "$1");
            String id = "00u" + (users.size() + 1);
            users.put(login, id);
            return FakeOkta.Response.json(200, "{\"id\":\"" + id + "\",\"status\":\"" + (r.query().contains("activate=true") ? "ACTIVE" : "STAGED") + "\"}");
        }));
        okta.on("PUT /api/v1/groups/", r -> limited(() -> new FakeOkta.Response(204, null, Map.of())));
    }

    Path csv(String... extraRows) throws Exception {
        List<String> lines = new ArrayList<>(Files.readAllLines(Path.of("sample-data/new-hires.csv")));
        lines.addAll(List.of(extraRows));
        Path f = tmp.resolve("hires.csv");
        Files.write(f, lines);
        return f;
    }

    BulkProvisioner.Summary run(boolean apply, String prefix, Path csv, Path audit) throws Exception {
        RateLimitedOkta client = new RateLimitedOkta(new OktaApi(okta.url(), "test-token", "SSWS"), sleeps::add, CLOCK, 5, 2);
        try (AuditLog log = new AuditLog(audit, CLOCK, "test", apply ? "apply" : "dry-run")) {
            return new BulkProvisioner(client, log, new BulkProvisioner.Options(apply, false, "00gSALES", prefix),
                new PrintStream(console, true, StandardCharsets.UTF_8)).run(BulkProvisioner.readCsv(csv, prefix));
        }
    }

    long writes() {
        return okta.requests.stream().filter(r -> !r.method().equals("GET")).count();
    }

    @Test
    void dryRunOnlyLooksUp() throws Exception {
        fakeUsersApi();
        BulkProvisioner.Summary s = run(false, "jd", csv(), tmp.resolve("a.jsonl"));
        assertThat(s.wouldCreate()).isEqualTo(5);
        assertThat(s.created()).isZero();
        assertThat(writes()).isZero();
        assertThat(okta.requests).allSatisfy(r -> assertThat(r.path()).startsWith("/api/v1/users/jd-"));
        assertThat(Files.readAllLines(tmp.resolve("a.jsonl"))).hasSize(6)
            .first().asString().contains("\"mode\":\"dry-run\"", "\"action\":\"would-create\"", "\"login\":\"jd-asha.rao@example.com\"");
        assertThat(console.toString(StandardCharsets.UTF_8)).contains("dry run: nothing was written");
    }

    @Test
    void secondRunCreatesNothing() throws Exception {
        fakeUsersApi();
        BulkProvisioner.Summary first = run(true, "jd", csv(), tmp.resolve("a.jsonl"));
        assertThat(first.created()).isEqualTo(5);
        assertThat(first.groupAdds()).isEqualTo(5);
        long postsAfterFirst = okta.requests.stream().filter(r -> r.method().equals("POST")).count();

        BulkProvisioner.Summary second = run(true, "jd", csv(), tmp.resolve("b.jsonl"));
        assertThat(second.created()).isZero();
        assertThat(second.existing()).isEqualTo(5);
        assertThat(okta.requests.stream().filter(r -> r.method().equals("POST")).count()).isEqualTo(postsAfterFirst);
        assertThat(users).hasSize(5).containsKey("jd-erik.svensson@example.com");
        assertThat(okta.requests.stream().filter(r -> r.method().equals("POST")).findFirst().orElseThrow().body())
            .contains("\"costCenter\":\"jd-SALES\"", "\"email\":\"jd-asha.rao@example.com\"");
    }

    @Test
    void a429WaitsUntilTheResetAndRetries() throws Exception {
        fakeUsersApi();
        every429 = 4;
        BulkProvisioner.Summary s = run(true, "jd", csv(), tmp.resolve("a.jsonl"));
        assertThat(s.created()).isEqualTo(5);
        assertThat(s.failed()).isZero();
        assertThat(s.retries()).isGreaterThan(0);
        // X-Rate-Limit-Reset is 3 s after NOW: wait 3000 ms plus 0-499 ms jitter
        assertThat(sleeps).hasSize(s.retries()).allSatisfy(ms -> assertThat(ms).isBetween(3000L, 3499L));
        assertThat(okta.requests).hasSize(15 + s.retries());   // 5 x (GET + POST + PUT), plus one repeat per 429
        assertThat(Files.readString(tmp.resolve("a.jsonl"))).contains("retries=" + s.retries());
    }

    @Test
    void slowsDownWhenTheBucketIsNearlyEmpty() throws Exception {
        fakeUsersApi();
        remaining = 1;   // at or below the low-water mark (2) on every response
        run(false, "jd", csv(), tmp.resolve("a.jsonl"));
        assertThat(sleeps).hasSize(5).allSatisfy(ms -> assertThat(ms).isBetween(3000L, 3499L));
    }

    @Test
    void aBadRowIsReportedAndTheRunGoesOn() throws Exception {
        fakeUsersApi();
        BulkProvisioner.Summary s = run(true, "", csv("Bad,Email,not-an-email,bad.email@example.com,SALES"), tmp.resolve("a.jsonl"));
        assertThat(s.created()).isEqualTo(5);
        assertThat(s.failed()).isEqualTo(1);
        String audit = Files.readString(tmp.resolve("a.jsonl"));
        assertThat(audit).contains("\"action\":\"failed\"", "\"errorCode\":\"E0000001\"", "\"errorId\":\"oaeBAD\"",
            "Does not match required pattern");
        assertThat(console.toString(StandardCharsets.UTF_8)).contains("! failed       bad.email@example.com: HTTP 400 E0000001");
    }

    @Test
    void persistentServerErrorsGiveUpAfterMaxAttempts() throws Exception {
        okta.on("GET /api/v1/users/", r -> FakeOkta.Response.json(503, "{\"errorCode\":\"E0000009\",\"errorSummary\":\"Internal Server Error\",\"errorId\":\"oae503\"}"));
        BulkProvisioner.Summary s = run(true, "jd", csv(), tmp.resolve("a.jsonl"));
        assertThat(s.failed()).isEqualTo(5);
        assertThat(okta.requests).hasSize(25);                           // 5 rows x 5 attempts
        assertThat(sleeps.subList(0, 4)).satisfies(w -> {                // 500, 1000, 2000, 4000 ms + jitter
            assertThat(w.get(0)).isBetween(500L, 999L);
            assertThat(w.get(3)).isBetween(4000L, 4499L);
        });
    }

    @Test
    void theAuditLogNeverContainsTheToken() throws Exception {
        fakeUsersApi();
        run(true, "jd", csv(), tmp.resolve("a.jsonl"));
        assertThat(Files.readString(tmp.resolve("a.jsonl"))).doesNotContain("test-token").contains("\"oktaRequestId\":\"req");
        assertThat(okta.requests).allSatisfy(r -> assertThat(r.authorization()).isEqualTo("SSWS test-token"));
    }

    @Test
    void csvPrefixing() throws Exception {
        List<Map<String, String>> rows = BulkProvisioner.readCsv(Path.of("sample-data/new-hires.csv"), "jd");
        assertThat(rows).hasSize(5);
        assertThat(rows.get(0)).containsEntry("login", "jd-asha.rao@example.com").containsEntry("costCenter", "jd-SALES")
            .containsEntry("firstName", "Asha");
        assertThat(BulkProvisioner.readCsv(Path.of("sample-data/new-hires.csv"), "").get(0)).containsEntry("login", "asha.rao@example.com");
    }

    @Test
    void auditJsonEscaping() {
        assertThat(AuditLog.toJson(new java.util.LinkedHashMap<>(Map.of("m", "a \"b\"\n")))).isEqualTo("{\"m\":\"a \\\"b\\\"\\n\"}");
    }

    @Test
    void theLoginIsEncodedExactlyOnce() throws Exception {
        fakeUsersApi();
        users.put("jd-asha.rao@example.com", "00uEXISTING");
        run(false, "jd", csv(), tmp.resolve("a.jsonl"));
        assertThat(okta.requests.get(0).path()).isEqualTo("/api/v1/users/jd-asha.rao@example.com");
        assertThat(console.toString(StandardCharsets.UTF_8)).contains("= exists       jd-asha.rao@example.com (00uEXISTING");
    }
}
