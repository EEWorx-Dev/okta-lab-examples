package com.example.orders;

import static com.example.orders.DemoUsers.abhi;
import static com.example.orders.DemoUsers.abhiMobile;
import static com.example.orders.DemoUsers.elisha;
import static com.example.orders.DemoUsers.parth;
import static com.example.orders.DemoUsers.shwetha;
import static com.example.orders.DemoUsers.vishal;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Step 08: A-1001 Elisha, A-2001 Parth, A-3001 Abhi, A-3002 Shwetha. */
@SpringBootTest(properties = {
    "spring.security.oauth2.resourceserver.jwt.issuer-uri=https://127.0.0.1:9/oauth2/ausTEST",
    "spring.security.oauth2.resourceserver.jwt.audiences=api://orders"
})
@AutoConfigureMockMvc
class OwnershipTest {

    @Autowired MockMvc mvc;
    @MockitoBean JwtDecoder jwtDecoder;

    @Test
    void beanCheckBeforeTheMethod() throws Exception {
        mvc.perform(get("/api/authz/orders/A-1001").with(elisha())).andExpect(status().isOk())
            .andExpect(jsonPath("$.owner").value("elisha.ebenezer@eeworx.dev"));
        mvc.perform(get("/api/authz/orders/A-1001").with(parth())).andExpect(status().isForbidden());
        mvc.perform(get("/api/authz/orders/A-1001").with(abhi())).andExpect(status().isOk());        // admin
        mvc.perform(get("/api/authz/orders/A-1001").with(abhiMobile())).andExpect(status().isForbidden()); // capped
        mvc.perform(get("/api/authz/orders/NOPE").with(abhi())).andExpect(status().isNotFound());
        mvc.perform(get("/api/authz/orders/NOPE").with(elisha())).andExpect(status().isForbidden()); // no probing
    }

    @Test
    void postAuthorizeLooksAtTheResult() throws Exception {
        mvc.perform(get("/api/authz/orders/A-2001/post").with(parth())).andExpect(status().isOk());
        mvc.perform(get("/api/authz/orders/A-2001/post").with(shwetha())).andExpect(status().isOk());
        mvc.perform(get("/api/authz/orders/A-2001/post").with(elisha())).andExpect(status().isForbidden());
    }

    @Test
    void postFilterReturnsOnlyYourOrders() throws Exception {
        mvc.perform(get("/api/authz/orders").with(elisha())).andExpect(status().isOk())
            .andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].id").value("A-1001"));
        mvc.perform(get("/api/authz/orders").with(parth())).andExpect(status().isOk())
            .andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].id").value("A-2001"));
        mvc.perform(get("/api/authz/orders").with(abhi())).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(4)));
        mvc.perform(get("/api/authz/orders").with(vishal())).andExpect(status().isForbidden());   // @PreAuthorize first
    }
}
