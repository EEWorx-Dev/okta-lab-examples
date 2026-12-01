package com.example.orders;

import static com.example.orders.DemoUsers.abhi;
import static com.example.orders.DemoUsers.elisha;
import static com.example.orders.DemoUsers.parth;
import static com.example.orders.DemoUsers.token;
import static com.example.orders.DemoUsers.vishal;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Step 05: every demo user's token has ALL orders scopes, so only the user's permissions decide. */
@SpringBootTest(properties = {
    "spring.security.oauth2.resourceserver.jwt.issuer-uri=https://127.0.0.1:9/oauth2/ausTEST",
    "spring.security.oauth2.resourceserver.jwt.audiences=api://orders"
})
@AutoConfigureMockMvc
@DirtiesContext
class OrdersApiTest {

    @Autowired MockMvc mvc;
    @MockitoBean JwtDecoder jwtDecoder;

    static MockHttpServletRequestBuilder newOrder() {
        return post("/api/orders").contentType(MediaType.APPLICATION_JSON).content("{\"item\":\"Pen\",\"total\":2.5}");
    }

    @Test
    void healthAndNoToken() throws Exception {
        mvc.perform(get("/healthz")).andExpect(status().isOk());
        mvc.perform(get("/api/orders")).andExpect(status().isUnauthorized());
    }

    @Test
    void customersCanOnlyRead() throws Exception {
        mvc.perform(get("/api/orders").with(elisha())).andExpect(status().isOk());
        mvc.perform(newOrder().with(elisha())).andExpect(status().isForbidden());
        // the token HAS SCOPE_orders:delete, but Elisha has no PERM_orders:delete
        mvc.perform(delete("/api/orders/A-1001").with(elisha())).andExpect(status().isForbidden());
    }

    @Test
    void salesCanReadAndCreate() throws Exception {
        mvc.perform(newOrder().with(parth())).andExpect(status().isCreated());
        mvc.perform(delete("/api/orders/A-1001").with(parth())).andExpect(status().isForbidden());
    }

    @Test
    void fcAdminsCanDelete() throws Exception {
        mvc.perform(delete("/api/orders/A-1001").with(abhi())).andExpect(status().isNoContent());
    }

    @Test
    void noOrdersGroupMeansNoAccess() throws Exception {
        mvc.perform(get("/api/orders").with(vishal())).andExpect(status().isForbidden());
    }

    @Test
    void permissionWithoutScopeIsStillDenied() throws Exception {
        // Parth may create, but this client did not ask for orders:create
        mvc.perform(newOrder().with(token("parth.dubey@firstcitizens.com", List.of("openid", "orders:read"),
                List.of("orders:read", "orders:create"), List.of("Sales"))))
            .andExpect(status().isForbidden());
    }
}
