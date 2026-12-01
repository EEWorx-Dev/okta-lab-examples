package com.example.orders;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Step 04: scopes. GET needs orders:read, POST orders:create, DELETE orders:delete. */
@SpringBootTest(properties = {
    "spring.security.oauth2.resourceserver.jwt.issuer-uri=https://127.0.0.1:9/oauth2/ausTEST",
    "spring.security.oauth2.resourceserver.jwt.audiences=api://orders"
})
@AutoConfigureMockMvc
@DirtiesContext
class OrdersApiTest {

    @Autowired MockMvc mvc;
    @MockitoBean JwtDecoder jwtDecoder;

    /** An Okta-style access token: scopes in "scp" (a list), not the "scope" string jwt() adds by default. */
    static JwtRequestPostProcessor token(String... scopes) {
        return jwt().jwt(j -> j.claims(c -> c.remove("scope")).subject("student@example.com").claim("scp", List.of(scopes)));
    }

    @Test
    void healthIsStillOpen() throws Exception {
        mvc.perform(get("/healthz")).andExpect(status().isOk());
    }

    @Test
    void noTokenIs401() throws Exception {
        mvc.perform(get("/api/orders")).andExpect(status().isUnauthorized());
        when(jwtDecoder.decode("wrong-aud")).thenThrow(new BadJwtException("The aud claim is not valid"));
        mvc.perform(get("/api/orders").header("Authorization", "Bearer wrong-aud")).andExpect(status().isUnauthorized());
    }

    @Test
    void readScopeCanOnlyRead() throws Exception {
        mvc.perform(get("/api/orders").with(token("openid", "orders:read"))).andExpect(status().isOk());
        mvc.perform(post("/api/orders").with(token("openid", "orders:read"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"item\":\"Pen\",\"total\":2.5}"))
            .andExpect(status().isForbidden())
            .andExpect(header().string("WWW-Authenticate", containsString("insufficient_scope")));
        mvc.perform(delete("/api/orders/A-1001").with(token("orders:read"))).andExpect(status().isForbidden());
    }

    @Test
    void eachMethodNeedsItsOwnScope() throws Exception {
        mvc.perform(get("/api/orders").with(token("openid"))).andExpect(status().isForbidden());
        mvc.perform(post("/api/orders").with(token("orders:create"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"item\":\"Pen\",\"total\":2.5}"))
            .andExpect(status().isCreated());
        mvc.perform(delete("/api/orders/A-1001").with(token("orders:delete"))).andExpect(status().isNoContent());
    }
}
