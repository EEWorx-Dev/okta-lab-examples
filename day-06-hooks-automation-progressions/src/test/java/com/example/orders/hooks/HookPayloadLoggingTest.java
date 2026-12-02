package com.example.orders.hooks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Classroom demo: hook request and response JSON is logged at INFO, pretty-printed, and the hook secret never appears.
 */
@SpringBootTest(properties = {
    "spring.security.oauth2.resourceserver.jwt.issuer-uri=https://127.0.0.1:9/oauth2/ausTEST",
    "spring.security.oauth2.resourceserver.jwt.audiences=api://orders",
    "app.hooks.secret=" + HookPayloadLoggingTest.SECRET,
    "app.hooks.log-payloads=true"
})
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class HookPayloadLoggingTest {

    static final String SECRET = "Basic test-only-hook-secret";

    @Autowired MockMvc mvc;
    @MockitoBean JwtDecoder jwtDecoder;

    @Test
    void tokenHookLogsPrettyRequestAndResponseAndMasksTheSecret(CapturedOutput out) throws Exception {
        String body = new ClassPathResource("okta/token-hook-request.json").getContentAsString(StandardCharsets.UTF_8);
        mvc.perform(post("/okta/token").header("Authorization", SECRET)
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.commands[0].value[0].path").value("/claims/customerTier"));

        String logs = out.getAll();
        assertThat(logs).contains("=== HOOK REQUEST POST /okta/token ===");
        assertThat(logs).contains("=== HOOK RESPONSE 200 ===");
        assertThat(logs).contains("Authorization: [masked]");
        assertThat(logs).contains("\"eventType\" : \"com.okta.oauth2.tokens.transform\"");
        assertThat(logs).contains("\"type\" : \"com.okta.access.patch\"");
        assertThat(logs).contains("\"path\" : \"/claims/customerTier\"");
        assertThat(logs).contains("\"value\" : \"gold\"");
        assertThat(logs).doesNotContain(SECRET);
        assertThat(logs).doesNotContain("test-only-hook-secret");
    }

    @Test
    void verificationGetLogsTheChallengeAndTheEchoedBody(CapturedOutput out) throws Exception {
        mvc.perform(get("/okta/events").header("Authorization", SECRET)
                .header("X-Okta-Verification-Challenge", "demo-challenge-42"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.verification").value("demo-challenge-42"));

        String logs = out.getAll();
        assertThat(logs).contains("=== HOOK REQUEST GET /okta/events ===");
        assertThat(logs).contains("=== HOOK RESPONSE 200 ===");
        assertThat(logs).contains("X-Okta-Verification-Challenge: demo-challenge-42");
        assertThat(logs).contains("\"verification\" : \"demo-challenge-42\"");
        assertThat(logs).contains("Authorization: [masked]");
        assertThat(logs).doesNotContain(SECRET);
    }

    @Test
    void rejectedCallStillLogsTheRequestAndMasksTheSecret(CapturedOutput out) throws Exception {
        mvc.perform(post("/okta/events").header("Authorization", "Basic nope")
                .contentType(MediaType.APPLICATION_JSON).content("{\"data\":{\"events\":[]}}"))
            .andExpect(status().isUnauthorized());

        String logs = out.getAll();
        assertThat(logs).contains("=== HOOK REQUEST POST /okta/events ===");
        assertThat(logs).contains("=== HOOK RESPONSE 401 ===");
        assertThat(logs).contains("\"events\"");
        assertThat(logs).contains("Authorization: [masked]");
        assertThat(logs).doesNotContain(SECRET);
        assertThat(logs).doesNotContain("Basic nope"); // this is a guess, not the configured secret, but still an auth header
    }
}
