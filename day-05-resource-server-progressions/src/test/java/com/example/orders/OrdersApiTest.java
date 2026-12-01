package com.example.orders;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

/** Step 02: Spring Security is on. /healthz stays open, everything else needs a login (HTTP Basic for now). */
@SpringBootTest(properties = {
    "spring.security.user.name=student",      // fixed test user instead of the generated password
    "spring.security.user.password=test-only"
})
@AutoConfigureMockMvc
@DirtiesContext
class OrdersApiTest {

    @Autowired MockMvc mvc;

    @Test
    void healthIsStillOpen() throws Exception {
        mvc.perform(get("/healthz")).andExpect(status().isOk());
    }

    @Test
    void ordersNeedALogin() throws Exception {
        mvc.perform(get("/api/orders")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/orders").with(httpBasic("student", "wrong"))).andExpect(status().isUnauthorized());
    }

    @Test
    void basicLoginWorks() throws Exception {
        mvc.perform(get("/api/orders").with(httpBasic("student", "test-only"))).andExpect(status().isOk());
        mvc.perform(post("/api/orders").with(httpBasic("student", "test-only"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"item\":\"Pen\",\"total\":2.5}"))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.createdBy").value("student"));
    }
}
