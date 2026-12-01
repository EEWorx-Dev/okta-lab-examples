package com.example.orders;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Step 03: Bearer tokens. jwt() from spring-security-test puts a ready-made Jwt in the security context,
 * so no test ever calls Okta. The issuer below is unreachable on purpose.
 */
@SpringBootTest(properties = {
    "spring.security.oauth2.resourceserver.jwt.issuer-uri=https://127.0.0.1:9/oauth2/ausTEST",
    "spring.security.oauth2.resourceserver.jwt.audiences=api://orders"
})
@AutoConfigureMockMvc
@DirtiesContext
class OrdersApiTest {

    @Autowired MockMvc mvc;
    @MockitoBean JwtDecoder jwtDecoder;   // stands in for the Okta decoder (JWKS + iss/aud/exp checks)

    @Test
    void healthIsStillOpen() throws Exception {
        mvc.perform(get("/healthz")).andExpect(status().isOk());
    }

    @Test
    void noTokenIs401WithBearerChallenge() throws Exception {
        mvc.perform(get("/api/orders")).andExpect(status().isUnauthorized())
            .andExpect(header().string("WWW-Authenticate", containsString("Bearer")));
    }

    @Test
    void tokenTheDecoderRejectsIs401InvalidToken() throws Exception {
        // what the real decoder does for a token with the wrong audience, a wrong issuer or a bad signature
        when(jwtDecoder.decode("wrong-aud")).thenThrow(new BadJwtException("The aud claim is not valid"));
        mvc.perform(get("/api/orders").header("Authorization", "Bearer wrong-aud"))
            .andExpect(status().isUnauthorized())
            .andExpect(header().string("WWW-Authenticate", containsString("invalid_token")));
    }

    @Test
    void anyValidTokenCanCallTheApiForNow() throws Exception {
        mvc.perform(get("/api/orders").with(jwt().jwt(j -> j.subject("elisha.ebenezer@eeworx.dev"))))
            .andExpect(status().isOk());
        mvc.perform(post("/api/orders").with(jwt().jwt(j -> j.subject("elisha.ebenezer@eeworx.dev")))
                .contentType(MediaType.APPLICATION_JSON).content("{\"item\":\"Pen\",\"total\":2.5}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.createdBy").value("elisha.ebenezer@eeworx.dev"));   // token "sub"
    }
}
