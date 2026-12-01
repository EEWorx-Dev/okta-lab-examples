package com.example.orders.ops;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Step 16: the System Log reader against a fake Okta: filter, Link rel="next" pagination, errors. */
class SystemLogClientTest {

    final FakeOkta okta = new FakeOkta();
    final Instant until = Instant.parse("2026-12-02T06:00:00Z");
    final Instant since = Instant.parse("2026-12-01T06:00:00Z");

    @AfterEach
    void stop() {
        okta.close();
    }

    static String event(String uuid, String type, String target) {
        return """
            {"uuid":"%s","published":"2026-12-02T04:20:30.112Z","eventType":"%s","displayMessage":"x",
             "actor":{"id":"00uADMIN","type":"User","alternateId":"trainer@example.com","displayName":"Lab Trainer"},
             "outcome":{"result":"SUCCESS"},"target":[{"id":"00uT","type":"User","alternateId":"%s","displayName":"T"}]}
            """.formatted(uuid, type, target);
    }

    SystemLogClient client() {
        return new SystemLogClient(new OktaApi(okta.url(), "test-token", "SSWS"));
    }

    void twoPages() {
        String next = okta.url() + "/api/v1/logs?after=CURSOR2&limit=2";
        okta.on("GET /api/v1/logs", r -> r.query().contains("after=CURSOR2")
            ? new FakeOkta.Response(200, "[" + event("u3", "user.lifecycle.deactivate", "jd-ben@example.com") + "]",
                Map.of("Link", List.of("<" + next + ">; rel=\"self\"")))
            : new FakeOkta.Response(200, "[" + event("u1", "user.lifecycle.create", "jd-asha@example.com") + ","
                + event("u2", "user.lifecycle.create", "ab-ivy@example.com") + "]",
                Map.of("Link", List.of("<" + okta.url() + "/api/v1/logs?limit=2>; rel=\"self\"", "<" + next + ">; rel=\"next\""))));
    }

    @Test
    void followsTheNextLinkUntilTheLastPage() {
        twoPages();
        SystemLogClient.Page page = client().read("eventType sw \"user.lifecycle\"", null, since, until, 2, 0);
        assertThat(page.pages()).isEqualTo(2);
        assertThat(page.truncated()).isFalse();
        assertThat(page.events()).extracting(SystemLogClient.LogEvent::uuid).containsExactly("u1", "u2", "u3");
        assertThat(page.events().get(0).targets()).containsExactly("jd-asha@example.com");
        assertThat(page.events().get(0).actor()).isEqualTo("trainer@example.com");
    }

    @Test
    void sendsTheFilterBoundsAndAuthorization() {
        twoPages();
        client().read("eventType sw \"user.lifecycle\"", "jd-asha", since, until, 2, 0);
        FakeOkta.Request first = okta.requests.get(0);
        String q = URLDecoder.decode(first.query(), StandardCharsets.UTF_8);
        assertThat(q).contains("filter=eventType sw \"user.lifecycle\"", "since=2026-12-01T06:00:00Z",
            "until=2026-12-02T06:00:00Z", "sortOrder=ASCENDING", "limit=2", "q=jd-asha");
        assertThat(first.authorization()).isEqualTo("SSWS test-token");
        assertThat(okta.requests.get(1).query()).isEqualTo("after=CURSOR2&limit=2");   // the next link, untouched
    }

    @Test
    void maxPagesStopsEarly() {
        twoPages();
        SystemLogClient.Page page = client().read(null, null, since, until, 2, 1);
        assertThat(page.events()).hasSize(2);
        assertThat(page.truncated()).isTrue();
    }

    @Test
    void prefixMatchesActorOrTarget() {
        twoPages();
        List<SystemLogClient.LogEvent> mine = client().read(null, null, since, until, 2, 0).events().stream()
            .filter(e -> e.mentions("jd")).toList();
        assertThat(mine).extracting(SystemLogClient.LogEvent::uuid).containsExactly("u1", "u3");
    }

    @Test
    void aMalformedFilterIsAnOktaError() {
        okta.on("GET /api/v1/logs", r -> FakeOkta.Response.json(400,
            "{\"errorCode\":\"E0000031\",\"errorSummary\":\"Invalid search criteria.\",\"errorId\":\"oaeTEST\",\"errorCauses\":[]}"));
        assertThatThrownBy(() -> client().read("eventType eq user", null, since, until, 2, 0))
            .isInstanceOf(OktaApiException.class)
            .hasMessageContaining("E0000031").hasMessageContaining("oaeTEST")
            .satisfies(e -> assertThat(((OktaApiException) e).status()).isEqualTo(400));
    }

    @Test
    void needsADomainAndAToken() {
        assertThatThrownBy(() -> new SystemLogClient(new OktaApi("", "t", null)).read(null, null, since, until, 2, 0))
            .hasMessageContaining("OKTA_DOMAIN");
        assertThatThrownBy(() -> new SystemLogClient(new OktaApi(okta.url(), "", null)).read(null, null, since, until, 2, 0))
            .hasMessageContaining("OKTA_TOKEN");
    }

    @Test
    void theTokenNeverAppearsInToString() {
        assertThat(new OktaApi("https://x.okta.com/", "sekrit-value", "SSWS").toString())
            .doesNotContain("sekrit").contains("token=(set)", "domain=https://x.okta.com");
    }

    @Test
    void nextLinkParsing() {
        assertThat(SystemLogClient.nextLink(List.of("<https://o/api/v1/logs?after=1>; rel=\"next\"")))
            .isEqualTo(URI.create("https://o/api/v1/logs?after=1"));
        assertThat(SystemLogClient.nextLink(List.of("<https://o/api/v1/logs>; rel=\"self\""))).isNull();
        assertThat(SystemLogClient.nextLink(null)).isNull();
    }
}
