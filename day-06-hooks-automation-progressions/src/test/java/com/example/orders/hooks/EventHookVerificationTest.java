package com.example.orders.hooks;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Step 12: the one-time verification GET and a plain delivery POST, with a sample Okta payload.
 * Step 13: every call now carries the hook secret (Okta sends it on the verification GET too).
 */
@SpringBootTest(properties = {
    "spring.security.oauth2.resourceserver.jwt.issuer-uri=https://127.0.0.1:9/oauth2/ausTEST",
    "spring.security.oauth2.resourceserver.jwt.audiences=api://orders",
    "app.hooks.secret=" + EventHookVerificationTest.SECRET
})
@AutoConfigureMockMvc
class EventHookVerificationTest {

    static final String SECRET = "Basic test-only-hook-secret";

    @Autowired MockMvc mvc;
    @MockitoBean JwtDecoder jwtDecoder;

    static String sample(String name) throws Exception {
        return new ClassPathResource("okta/" + name).getContentAsString(StandardCharsets.UTF_8);
    }

    @Test
    void echoesTheVerificationChallengeAsJson() throws Exception {
        mvc.perform(get("/okta/events").header("Authorization", SECRET).header("X-Okta-Verification-Challenge", "PZ6E8nYH2Z1vqF0iwmYQWyN7hO0UNyvt"))
            .andExpect(status().isOk())
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
            .andExpect(jsonPath("$.verification").value("PZ6E8nYH2Z1vqF0iwmYQWyN7hO0UNyvt"));
    }

    @Test
    void headerNameIsCaseInsensitive() throws Exception {
        mvc.perform(get("/okta/events").header("Authorization", SECRET).header("x-okta-verification-challenge", "abc123"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.verification").value("abc123"));
    }

    @Test
    void missingChallengeIsABadRequest() throws Exception {
        mvc.perform(get("/okta/events").header("Authorization", SECRET)).andExpect(status().isBadRequest());
    }

    @Test
    void deliveryIsAcknowledgedWithoutABearerToken() throws Exception {
        mvc.perform(post("/okta/events").header("Authorization", SECRET).contentType(MediaType.APPLICATION_JSON).content(sample("event-hook-user-lifecycle.json")))
            .andExpect(status().isOk());
    }

    @Test
    void theOrdersApiStillNeedsAToken() throws Exception {
        mvc.perform(get("/api/orders")).andExpect(status().isUnauthorized());
    }
}
