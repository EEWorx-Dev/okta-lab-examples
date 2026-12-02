package com.example.orders;

import static com.example.orders.DemoUsers.ALL_SCOPES;
import static com.example.orders.DemoUsers.abhi;
import static com.example.orders.DemoUsers.token;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.orders.hooks.BlockedUsers;
import com.example.orders.hooks.EventProcessor;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;

/**
 * Step 13b: the event hook does real work. Okta says "deactivate" -> the API refuses the user even though their access
 * token is still valid; "activate" -> allowed again; "create" -> a default tier record (Step 14's token hook issues it).
 * No lab prefix here (the prefix filter is covered in EventHookProcessingTest).
 */
@SpringBootTest(properties = {
    "spring.security.oauth2.resourceserver.jwt.issuer-uri=https://127.0.0.1:9/oauth2/ausTEST",
    "spring.security.oauth2.resourceserver.jwt.audiences=api://orders",
    "app.hooks.secret=Basic test-only-hook-secret",
    "app.hooks.new-user-tier=silver"
})
@AutoConfigureMockMvc
class OffboardingOnboardingTest {

    static final String LOGIN = "jd-leaver@example.com";
    static final String ID = "00uLEAVER001";

    @Autowired MockMvc mvc;
    @Autowired EventProcessor processor;
    @Autowired BlockedUsers blocked;
    @Autowired OrderStore orders;
    @Autowired com.example.orders.hooks.CustomerTierDirectory tiers;
    @MockitoBean JwtDecoder jwtDecoder;

    @BeforeEach
    void reset() {
        processor.clear();
        blocked.clear();
    }

    /** A one-event Okta delivery, shaped like the sample in event-hook-user-lifecycle.json. */
    static MockHttpServletRequestBuilder event(String type, String login, String id, String result) {
        String body = """
            {"eventType":"com.okta.event_hook","eventId":"%s","data":{"events":[{
              "uuid":"%s","published":"2026-12-02T04:30:00.000Z","eventType":"%s","outcome":{"result":"%s"},
              "actor":{"id":"00uADMINTEST","type":"User","alternateId":"trainer@example.com"},
              "target":[{"id":"%s","type":"User","alternateId":"%s"}]}]}}
            """.formatted(UUID.randomUUID(), UUID.randomUUID(), type, result, id, login);
        return rawDelivery(body);
    }

    static MockHttpServletRequestBuilder rawDelivery(String body) {
        return post("/okta/events").header("Authorization", "Basic test-only-hook-secret")
            .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    static JwtRequestPostProcessor leaver() {
        return token(LOGIN, ALL_SCOPES, List.of("orders:read", "orders:create", "orders:delete"), List.of("Everyone", "Sales"));
    }

    static final String ORDER = "{\"item\":\"pen\",\"total\":1.5}";

    private void assertLatestOutcome(String eventType, String outcome) throws Exception {
        mvc.perform(get("/api/hooks/events").with(abhi())).andExpect(status().isOk())
            .andExpect(jsonPath("$[0].eventType").value(eventType))
            .andExpect(jsonPath("$[0].outcome").value(outcome));
    }

    @Test
    void deactivateBlocksTheUserEvenWithAValidToken() throws Exception {
        mvc.perform(get("/api/orders").with(leaver())).andExpect(status().isOk());   // before: fine

        mvc.perform(event("user.lifecycle.deactivate", LOGIN, ID, "SUCCESS")).andExpect(status().isOk());
        assertLatestOutcome("user.lifecycle.deactivate", "blocked");

        mvc.perform(get("/api/orders").with(leaver())).andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error").value("user_blocked"));
        mvc.perform(post("/api/orders").with(leaver()).contentType(MediaType.APPLICATION_JSON).content(ORDER))
            .andExpect(status().isForbidden());
        // everyone else is unaffected
        mvc.perform(get("/api/orders").with(abhi())).andExpect(status().isOk());
        mvc.perform(get("/api/hooks/blocked").with(abhi())).andExpect(status().isOk())
            .andExpect(jsonPath("$", hasSize(1)))
            .andExpect(jsonPath("$[0].login").value(LOGIN))
            .andExpect(jsonPath("$[0].id").value(ID));
    }

    /** Step 15 + 13b: a gold customer may use the express endpoint, until Okta says the account is deactivated. */
    @Test
    void aBlockedGoldCustomerLosesTheExpressEndpointToo() throws Exception {
        JwtRequestPostProcessor gold = token(LOGIN, ALL_SCOPES, List.of("orders:read", "orders:create"), List.of("Everyone", "Sales"), "gold");
        mvc.perform(post("/api/orders/express").with(gold).contentType(MediaType.APPLICATION_JSON).content(ORDER))
            .andExpect(status().isCreated());
        mvc.perform(event("user.lifecycle.deactivate", LOGIN, ID, "SUCCESS")).andExpect(status().isOk());
        mvc.perform(post("/api/orders/express").with(gold).contentType(MediaType.APPLICATION_JSON).content(ORDER))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("user_blocked"));
    }

    @Test
    void theBlockedUsersOrdersAreMarkedLocked() throws Exception {
        orders.create("laptop", 900, LOGIN);
        mvc.perform(get("/api/orders").with(abhi())).andExpect(status().isOk())
            .andExpect(jsonPath("$[?(@.createdBy=='" + LOGIN + "')].locked").value(false));

        mvc.perform(event("user.lifecycle.deactivate", LOGIN, ID, "SUCCESS")).andExpect(status().isOk());
        mvc.perform(get("/api/orders").with(abhi())).andExpect(status().isOk())
            .andExpect(jsonPath("$[?(@.createdBy=='" + LOGIN + "')].locked").value(true))
            .andExpect(jsonPath("$[?(@.createdBy=='seed')].locked").value(false));

        mvc.perform(event("user.lifecycle.activate", LOGIN, ID, "SUCCESS")).andExpect(status().isOk());
        mvc.perform(get("/api/orders").with(abhi())).andExpect(status().isOk())
            .andExpect(jsonPath("$[?(@.createdBy=='" + LOGIN + "')].locked").value(false));
    }

    @Test
    void reactivateUnblocks() throws Exception {
        mvc.perform(event("user.lifecycle.deactivate", LOGIN, ID, "SUCCESS")).andExpect(status().isOk());
        mvc.perform(get("/api/orders").with(leaver())).andExpect(status().isForbidden());

        mvc.perform(event("user.lifecycle.reactivate", LOGIN, ID, "SUCCESS")).andExpect(status().isOk());
        assertLatestOutcome("user.lifecycle.reactivate", "unblocked");
        mvc.perform(get("/api/orders").with(leaver())).andExpect(status().isOk());
        mvc.perform(get("/api/hooks/blocked").with(abhi())).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void suspendAndUnsuspendWorkLikeDeactivateAndActivate() throws Exception {
        mvc.perform(event("user.lifecycle.suspend", LOGIN, ID, "SUCCESS")).andExpect(status().isOk());
        assertLatestOutcome("user.lifecycle.suspend", "blocked");
        mvc.perform(get("/api/orders").with(leaver())).andExpect(status().isForbidden());
        mvc.perform(event("user.lifecycle.unsuspend", LOGIN, ID, "SUCCESS")).andExpect(status().isOk());
        assertLatestOutcome("user.lifecycle.unsuspend", "unblocked");
        mvc.perform(get("/api/orders").with(leaver())).andExpect(status().isOk());
    }

    @Test
    void aSecondDeactivateAndAnUnneededActivateAreHarmless() throws Exception {
        mvc.perform(event("user.lifecycle.activate", LOGIN, ID, "SUCCESS")).andExpect(status().isOk());
        assertLatestOutcome("user.lifecycle.activate", "was-not-blocked");
        mvc.perform(event("user.lifecycle.deactivate", LOGIN, ID, "SUCCESS")).andExpect(status().isOk());
        mvc.perform(event("user.lifecycle.deactivate", LOGIN, ID, "SUCCESS")).andExpect(status().isOk());   // a new event, same user
        assertLatestOutcome("user.lifecycle.deactivate", "already-blocked");
        mvc.perform(get("/api/hooks/blocked").with(abhi())).andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    void anOktaFailureDoesNotBlockAnyone() throws Exception {
        mvc.perform(event("user.lifecycle.deactivate", LOGIN, ID, "FAILURE")).andExpect(status().isOk());
        assertLatestOutcome("user.lifecycle.deactivate", "ignored (FAILURE)");
        mvc.perform(get("/api/orders").with(leaver())).andExpect(status().isOk());
    }

    @Test
    void aReplayedDeactivateIsSkippedAsADuplicate() throws Exception {
        String body = """
            {"eventType":"com.okta.event_hook","eventId":"d1","data":{"events":[{"uuid":"fixed-uuid-1",
             "eventType":"user.lifecycle.deactivate","outcome":{"result":"SUCCESS"},
             "target":[{"id":"%s","type":"User","alternateId":"%s"}]}]}}""".formatted(ID, LOGIN);
        mvc.perform(rawDelivery(body)).andExpect(status().isOk());
        mvc.perform(rawDelivery(body)).andExpect(status().isOk());
        assertLatestOutcome("user.lifecycle.deactivate", "duplicate");
        mvc.perform(get("/api/hooks/events").with(abhi())).andExpect(jsonPath("$[1].outcome").value("blocked"));
    }

    @Test
    void theUserIsAlsoBlockedByOktaIdWhenTheTokenCarriesIt() throws Exception {
        mvc.perform(event("user.lifecycle.deactivate", LOGIN, ID, "SUCCESS")).andExpect(status().isOk());
        JwtRequestPostProcessor otherSub = org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
            .jwt().jwt(j -> j.subject("someone-else@example.com").claim("uid", ID).claim("scp", ALL_SCOPES))
            .authorities(new org.springframework.security.core.authority.SimpleGrantedAuthority("SCOPE_orders:read"));
        mvc.perform(get("/api/orders").with(otherSub)).andExpect(status().isForbidden());
    }

    @Test
    void createProvisionsADefaultTierRecordOnce() throws Exception {
        String newLogin = "jd-new.joiner@example.com";
        org.junit.jupiter.api.Assertions.assertTrue(tiers.find(newLogin).isEmpty());

        mvc.perform(event("user.lifecycle.create", newLogin, "00uNEW", "SUCCESS")).andExpect(status().isOk());
        assertLatestOutcome("user.lifecycle.create", "provisioned");
        org.junit.jupiter.api.Assertions.assertEquals("silver", tiers.find(newLogin.toUpperCase()).orElseThrow());   // case-insensitive

        mvc.perform(event("user.lifecycle.create", newLogin, "00uNEW", "SUCCESS")).andExpect(status().isOk());
        assertLatestOutcome("user.lifecycle.create", "already-provisioned");
    }

    @Test
    void createNeverOverwritesAnExistingTier() throws Exception {
        tiers.provisionIfAbsent("parth.dubey@firstcitizens.com", "gold");
        mvc.perform(event("user.lifecycle.create", "parth.dubey@firstcitizens.com", "00uPARTH", "SUCCESS")).andExpect(status().isOk());
        assertLatestOutcome("user.lifecycle.create", "already-provisioned");
        org.junit.jupiter.api.Assertions.assertEquals("gold", tiers.find("parth.dubey@firstcitizens.com").orElseThrow());
    }

    @Test
    void otherEventTypesAreStillJustProcessed() throws Exception {
        mvc.perform(event("user.session.start", LOGIN, ID, "SUCCESS")).andExpect(status().isOk());
        assertLatestOutcome("user.session.start", "processed");
    }

    @Test
    void onlyAdminsMayListBlockedUsers() throws Exception {
        mvc.perform(get("/api/hooks/blocked")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/hooks/blocked").with(DemoUsers.elisha())).andExpect(status().isForbidden());
    }

    /** The sample payloads the README sends with curl really do what the README says. */
    @Test
    void theReadmeSamplePayloadsWork() throws Exception {
        for (String[] c : new String[][] {{"deactivate", "blocked"}, {"activate", "unblocked"}, {"create", "provisioned"}}) {
            String body = new org.springframework.core.io.ClassPathResource("okta/event-hook-" + c[0] + ".json")
                .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
            mvc.perform(rawDelivery(body)).andExpect(status().isOk());
            assertLatestOutcome("user.lifecycle." + c[0], c[1]);
        }
    }
}
