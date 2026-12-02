package com.example.orders;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Step 14 + 13b: a user the event hook provisioned gets their tier from the token hook, in their very first token. */
@SpringBootTest(properties = {
    "spring.security.oauth2.resourceserver.jwt.issuer-uri=https://127.0.0.1:9/oauth2/ausTEST",
    "spring.security.oauth2.resourceserver.jwt.audiences=api://orders",
    "app.hooks.secret=Basic test-only-hook-secret"
})
@AutoConfigureMockMvc
class OnboardingTierTest {

    static final String LOGIN = "jd-first.token@example.com";
    @Autowired MockMvc mvc;
    @MockitoBean JwtDecoder jwtDecoder;

    private String issuedTier() throws Exception {
        String body = "{\"data\":{\"context\":{\"user\":{\"profile\":{\"login\":\"" + LOGIN + "\"}}},\"identity\":{\"claims\":{}},\"access\":{\"claims\":{}}}}";
        String json = mvc.perform(post("/okta/token").header("Authorization", "Basic test-only-hook-secret")
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isOk()).andExpect(jsonPath("$.commands[0].value[0].path").value("/claims/customerTier"))
            .andReturn().getResponse().getContentAsString();
        return com.jayway.jsonpath.JsonPath.read(json, "$.commands[0].value[0].value");
    }

    @Test
    void aUserProvisionedByTheEventHookGetsSilverInTheFirstToken() throws Exception {
        org.junit.jupiter.api.Assertions.assertEquals("standard", issuedTier());   // unknown user: the default

        String create = createEvent();
        mvc.perform(post("/okta/events").header("Authorization", "Basic test-only-hook-secret")
            .contentType(MediaType.APPLICATION_JSON).content(create)).andExpect(status().isOk());

        org.junit.jupiter.api.Assertions.assertEquals("silver", issuedTier());       // provisioned by user.lifecycle.create
    }

    private static String createEvent() {
        return "{\"eventId\":\"t14\",\"data\":{\"events\":[{\"uuid\":\"tier-create-1\",\"eventType\":\"user.lifecycle.create\","
            + "\"outcome\":{\"result\":\"SUCCESS\"},\"target\":[{\"id\":\"00uFIRST\",\"type\":\"User\",\"alternateId\":\"" + LOGIN + "\"}]}]}}";
    }
}
