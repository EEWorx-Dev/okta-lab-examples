package com.example.orders;

import static com.example.orders.DemoUsers.abhi;
import static com.example.orders.DemoUsers.vishal;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Step 09: CORS preflight without a token, and /whoami. */
@SpringBootTest(properties = {
    "spring.security.oauth2.resourceserver.jwt.issuer-uri=https://127.0.0.1:9/oauth2/ausTEST",
    "spring.security.oauth2.resourceserver.jwt.audiences=api://orders",
    "app.cors-allowed-origins=http://localhost:8085, https://spa.example.com"
})
@AutoConfigureMockMvc
class CorsAndWhoAmITest {

    static final String SPA = "http://localhost:8085";

    @Autowired MockMvc mvc;
    @MockitoBean JwtDecoder jwtDecoder;

    @Test
    void preflightFromTheSpaNeedsNoToken() throws Exception {
        mvc.perform(options("/api/orders").header("Origin", SPA)
                .header("Access-Control-Request-Method", "DELETE")
                .header("Access-Control-Request-Headers", "authorization"))
            .andExpect(status().isOk())
            .andExpect(header().string("Access-Control-Allow-Origin", SPA))
            .andExpect(header().string("Access-Control-Allow-Methods", "GET,POST,DELETE,OPTIONS"));
    }

    @Test
    void preflightFromAnotherSiteIsRejected() throws Exception {
        mvc.perform(options("/api/orders").header("Origin", "https://evil.example")
                .header("Access-Control-Request-Method", "GET"))
            .andExpect(status().isForbidden());
    }

    @Test
    void realCallsCarryTheCorsHeaders() throws Exception {
        mvc.perform(get("/api/orders").header("Origin", SPA).with(abhi())).andExpect(status().isOk())
            .andExpect(header().string("Access-Control-Allow-Origin", SPA))
            .andExpect(header().string("Access-Control-Expose-Headers", "WWW-Authenticate"));
        // even a 401 carries them, so the SPA can read the error
        mvc.perform(get("/api/orders").header("Origin", SPA)).andExpect(status().isUnauthorized())
            .andExpect(header().string("Access-Control-Allow-Origin", SPA));
    }

    @Test
    void whoamiListsAuthorities() throws Exception {
        mvc.perform(get("/whoami").with(abhi())).andExpect(status().isOk())
            .andExpect(jsonPath("$.name").value("Abhi.Gummaraju@firstcitizens.com"))
            .andExpect(jsonPath("$.scopes", hasItem("SCOPE_orders:read")))
            .andExpect(jsonPath("$.permissions", hasItem("PERM_admin")))
            .andExpect(jsonPath("$.roles", hasItem("ROLE_FC_ADMINS")));
        mvc.perform(get("/whoami").with(vishal())).andExpect(status().isOk())
            .andExpect(jsonPath("$.permissions", hasSize(0)));
        mvc.perform(get("/whoami")).andExpect(status().isUnauthorized());
    }
}
