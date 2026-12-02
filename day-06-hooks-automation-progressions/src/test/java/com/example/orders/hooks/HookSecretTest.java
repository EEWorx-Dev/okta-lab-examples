package com.example.orders.hooks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Step 13: the shared-secret check on /okta/**, and the constant-time compare itself. */
class HookSecretTest {

    static final String SECRET = "Basic test-only-hook-secret";
    static final String CHALLENGE = "X-Okta-Verification-Challenge";

    @Test
    void matchesOnlyTheExactValue() {
        HookSecret s = new HookSecret(SECRET);
        assertThat(s.isConfigured()).isTrue();
        assertThat(s.matches(SECRET)).isTrue();
        assertThat(s.matches("Basic test-only-hook-secreT")).isFalse();
        assertThat(s.matches("test-only-hook-secret")).isFalse();   // without the "Basic " Okta would send
        assertThat(s.matches(SECRET + " ")).isFalse();
        assertThat(s.matches("")).isFalse();
        assertThat(s.matches(null)).isFalse();
    }

    @Test
    void noSecretConfiguredMatchesNothing() {
        assertThat(new HookSecret("").isConfigured()).isFalse();
        assertThat(new HookSecret("").matches("")).isFalse();
        assertThat(new HookSecret(null).matches(null)).isFalse();
    }

    @Nested
    @SpringBootTest(properties = {
        "spring.security.oauth2.resourceserver.jwt.issuer-uri=https://127.0.0.1:9/oauth2/ausTEST",
        "spring.security.oauth2.resourceserver.jwt.audiences=api://orders",
        "app.hooks.secret=" + SECRET
    })
    @AutoConfigureMockMvc
    class WithASecret {

        @Autowired MockMvc mvc;
        @MockitoBean JwtDecoder jwtDecoder;

        @Test
        void verificationNeedsTheSecretToo() throws Exception {
            mvc.perform(get("/okta/events").header(CHALLENGE, "x")).andExpect(status().isUnauthorized());
            mvc.perform(get("/okta/events").header(CHALLENGE, "x").header("Authorization", "Basic wrong"))
                .andExpect(status().isUnauthorized());
            mvc.perform(get("/okta/events").header(CHALLENGE, "x").header("Authorization", SECRET))
                .andExpect(status().isOk());
        }

        @Test
        void deliveryWithAWrongSecretIsRejected() throws Exception {
            mvc.perform(post("/okta/events").header("Authorization", "Bearer some.jwt.token")
                    .contentType(MediaType.APPLICATION_JSON).content("{\"data\":{\"events\":[]}}"))
                .andExpect(status().isUnauthorized());
        }
    }

    @Nested
    @SpringBootTest(properties = {
        "spring.security.oauth2.resourceserver.jwt.issuer-uri=https://127.0.0.1:9/oauth2/ausTEST",
        "spring.security.oauth2.resourceserver.jwt.audiences=api://orders",
        "app.hooks.secret="
    })
    @AutoConfigureMockMvc
    class WithoutASecret {

        @Autowired MockMvc mvc;
        @MockitoBean JwtDecoder jwtDecoder;

        @Test
        void failsClosed() throws Exception {
            mvc.perform(get("/okta/events").header(CHALLENGE, "x")).andExpect(status().isUnauthorized());
            mvc.perform(get("/okta/events").header(CHALLENGE, "x").header("Authorization", "")).andExpect(status().isUnauthorized());
        }
    }
}
