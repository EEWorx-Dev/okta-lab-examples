package com.example.orders;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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

/** Step 01: no security yet, so anyone can read, create and delete. */
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext
class OrdersApiTest {

    @Autowired MockMvc mvc;

    @Test
    void healthIsOpen() throws Exception {
        mvc.perform(get("/healthz")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ok"));
    }

    @Test
    void anyoneCanCrudOrders() throws Exception {
        mvc.perform(get("/api/orders")).andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value("A-1001"));
        mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content("{\"item\":\"Pen\",\"total\":2.5}"))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.createdBy").value("anonymous"));
        mvc.perform(delete("/api/orders/A-1001")).andExpect(status().isNoContent());
        mvc.perform(delete("/api/orders/A-1001")).andExpect(status().isNotFound());
        mvc.perform(get("/api/orders")).andExpect(jsonPath("$", hasSize(1)));
    }
}
