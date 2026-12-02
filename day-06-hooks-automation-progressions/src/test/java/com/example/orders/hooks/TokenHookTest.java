package com.example.orders.hooks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Step 14: the token inline hook with a sample Okta request (com.okta.oauth2.tokens.transform). */
@SpringBootTest(properties = {
    "spring.security.oauth2.resourceserver.jwt.issuer-uri=https://127.0.0.1:9/oauth2/ausTEST",
    "spring.security.oauth2.resourceserver.jwt.audiences=api://orders",
    "app.hooks.secret=" + TokenHookTest.SECRET
})
@AutoConfigureMockMvc
class TokenHookTest {

    static final String SECRET = "Basic test-only-hook-secret";

    @Autowired MockMvc mvc;
    @MockitoBean JwtDecoder jwtDecoder;

    static String sample() throws Exception {
        return new ClassPathResource("okta/token-hook-request.json").getContentAsString(StandardCharsets.UTF_8);
    }

    static MockHttpServletRequestBuilder call(String body) {
        return post("/okta/token").header("Authorization", SECRET).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    void addsCustomerTierToTheAccessAndIdTokens() throws Exception {
        mvc.perform(call(sample())).andExpect(status().isOk())
            .andExpect(jsonPath("$.commands", hasSize(2)))
            .andExpect(jsonPath("$.commands[0].type").value("com.okta.access.patch"))
            .andExpect(jsonPath("$.commands[0].value[0].op").value("add"))
            .andExpect(jsonPath("$.commands[0].value[0].path").value("/claims/customerTier"))
            .andExpect(jsonPath("$.commands[0].value[0].value").value("gold"))   // Parth, mixed case in the request
            .andExpect(jsonPath("$.commands[1].type").value("com.okta.identity.patch"));
    }

    @Test
    void withoutAnIdTokenOnlyTheAccessTokenIsPatched() throws Exception {
        String noIdentity = "{\"eventType\":\"com.okta.oauth2.tokens.transform\",\"data\":{"
            + "\"context\":{\"user\":{\"profile\":{\"login\":\"abhi.gummaraju@firstcitizens.com\"}}},"
            + "\"access\":{\"claims\":{\"sub\":\"abhi.gummaraju@firstcitizens.com\"}}}}";
        mvc.perform(call(noIdentity)).andExpect(status().isOk())
            .andExpect(jsonPath("$.commands", hasSize(1)))
            .andExpect(jsonPath("$.commands[0].value[0].value").value("standard"));
    }

    @Test
    void unknownUsersGetTheDefaultTier() throws Exception {
        String unknown = "{\"data\":{\"access\":{\"claims\":{\"sub\":\"nobody@example.com\"}}}}";
        mvc.perform(call(unknown)).andExpect(status().isOk())
            .andExpect(jsonPath("$.commands[0].value[0].value").value("standard"));
    }

    @Test
    void wrongSecretIs401() throws Exception {
        mvc.perform(post("/okta/token").header("Authorization", "Basic nope").contentType(MediaType.APPLICATION_JSON)
                .content(sample()))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void directoryIgnoresCaseCommentsAndTheHeaderRow() throws Exception {
        CustomerTierDirectory d = new CustomerTierDirectory(new DefaultResourceLoader(), "classpath:customer-tiers.csv", "standard");
        assertThat(d.tierFor("SHWETHA.Doddahanumaiah@firstcitizens.com")).isEqualTo("platinum");
        assertThat(d.find("login")).isEmpty();
        assertThat(d.find("# Step 14: the \"external system\" for the token inline hook (think CRM or billing). login")).isEmpty();
        assertThat(d.tierFor(null)).isEqualTo("standard");
    }
}
