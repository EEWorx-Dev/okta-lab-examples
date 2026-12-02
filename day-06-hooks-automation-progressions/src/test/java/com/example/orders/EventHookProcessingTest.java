package com.example.orders;

import static com.example.orders.DemoUsers.abhi;
import static com.example.orders.DemoUsers.elisha;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.orders.hooks.EventProcessor;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Step 13: a sample Okta delivery with two events, sent twice. LAB_PREFIX=jd, so only jd-* users are processed.
 * GET /api/hooks/events (Day 5 JWT chain + PERM_admin) shows what happened.
 */
@SpringBootTest(properties = {
    "spring.security.oauth2.resourceserver.jwt.issuer-uri=https://127.0.0.1:9/oauth2/ausTEST",
    "spring.security.oauth2.resourceserver.jwt.audiences=api://orders",
    "app.hooks.secret=Basic test-only-hook-secret",
    "app.hooks.lab-prefix=jd"
})
@AutoConfigureMockMvc
class EventHookProcessingTest {

    @Autowired MockMvc mvc;
    @Autowired EventProcessor processor;
    @Autowired com.example.orders.hooks.BlockedUsers blocked;
    @MockitoBean JwtDecoder jwtDecoder;

    @BeforeEach
    void reset() {
        processor.clear();
        blocked.clear();
    }

    static MockHttpServletRequestBuilder delivery() throws Exception {
        String body = new ClassPathResource("okta/event-hook-user-lifecycle.json").getContentAsString(StandardCharsets.UTF_8);
        return post("/okta/events").header("Authorization", "Basic test-only-hook-secret")
            .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    void processesOwnEventsAndSkipsOtherPrefixes() throws Exception {
        mvc.perform(delivery()).andExpect(status().isOk());
        mvc.perform(get("/api/hooks/events").with(abhi())).andExpect(status().isOk())
            .andExpect(jsonPath("$", hasSize(2)))
            .andExpect(jsonPath("$[1].eventType").value("user.lifecycle.create"))
            .andExpect(jsonPath("$[1].targets").value("jd-hook.tester@example.com"))
            .andExpect(jsonPath("$[1].outcome").value("provisioned"))   // Step 13b: create = onboarding
            .andExpect(jsonPath("$[0].eventType").value("user.lifecycle.deactivate"))
            .andExpect(jsonPath("$[0].outcome").value("skipped"));
    }

    @Test
    void aReplayedDeliveryIsAcknowledgedButNotProcessedAgain() throws Exception {
        mvc.perform(delivery()).andExpect(status().isOk());
        mvc.perform(delivery()).andExpect(status().isOk());   // Okta's retry, or a replay: still 200
        mvc.perform(get("/api/hooks/events").with(abhi())).andExpect(status().isOk())
            .andExpect(jsonPath("$", hasSize(4)))
            .andExpect(jsonPath("$[0].outcome").value("duplicate"))
            .andExpect(jsonPath("$[1].outcome").value("duplicate"))
            .andExpect(jsonPath("$[0].uuid").value("5d1e7c2a-c0b2-11f1-9a2b-0b1c2d3e4f51"));
    }

    @Test
    void unknownFieldsAndEmptyDeliveriesAreFine() throws Exception {
        mvc.perform(post("/okta/events").header("Authorization", "Basic test-only-hook-secret")
                .contentType(MediaType.APPLICATION_JSON).content("{\"eventId\":\"x\",\"somethingNew\":true,\"data\":{}}"))
            .andExpect(status().isOk());
    }

    @Test
    void onlyAdminsMayReadTheEventList() throws Exception {
        mvc.perform(get("/api/hooks/events")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/hooks/events").with(elisha())).andExpect(status().isForbidden());
    }
}
