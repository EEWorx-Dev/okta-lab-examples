package com.example.orders.ops;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Step 16: the whole command (--app.mode=syslog) in a context WITHOUT a web server, against a fake Okta. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
    // the JwtDecoder bean reads the issuer while the environment is being prepared, before @DynamicPropertySource values exist
    properties = "spring.security.oauth2.resourceserver.jwt.issuer-uri=https://127.0.0.1:9/oauth2/ausTEST",
    args = {"--filter=eventType sw \"user.lifecycle\"", "--hours=24", "--prefix=jd"})
@ExtendWith(OutputCaptureExtension.class)
class SystemLogCommandTest {

    static final FakeOkta OKTA = new FakeOkta().on("GET /api/v1/logs", r -> new FakeOkta.Response(200,
        "[" + SystemLogClientTest.event("u1", "user.lifecycle.create", "jd-asha.rao@example.com") + ","
            + SystemLogClientTest.event("u2", "user.lifecycle.create", "ab-ivy@example.com") + "]",
        Map.of("Link", List.of("<http://ignored>; rel=\"self\""))));

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("app.mode", () -> "syslog");
        r.add("app.okta.domain", OKTA::url);
        r.add("app.okta.token", () -> "test-token");
        r.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> "https://127.0.0.1:9/oauth2/ausTEST");
    }

    @AfterAll
    static void stop() {
        OKTA.close();
    }

    @Test
    void printsOnlyMyEventsAndASummary(CapturedOutput out) {
        // the runner already ran while the context started
        assertThat(out.getOut()).contains("user.lifecycle.create", "target=jd-asha.rao@example.com")
            .doesNotContain("ab-ivy@example.com")
            .contains("1 of 2 event(s) shown", "1 page(s)", "(prefix jd-)")
            .doesNotContain("test-token");
        assertThat(OKTA.requests).hasSize(1);
        assertThat(OKTA.requests.get(0).authorization()).isEqualTo("Bearer test-token");
    }
}
