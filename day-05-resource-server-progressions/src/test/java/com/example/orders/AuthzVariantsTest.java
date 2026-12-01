package com.example.orders;

import static com.example.orders.DemoUsers.abhi;
import static com.example.orders.DemoUsers.abhiMobile;
import static com.example.orders.DemoUsers.elisha;
import static com.example.orders.DemoUsers.parth;
import static com.example.orders.DemoUsers.token;
import static com.example.orders.DemoUsers.vishal;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Step 06: one test per @PreAuthorize / @Secured / @RolesAllowed style. */
@SpringBootTest(properties = {
    "spring.security.oauth2.resourceserver.jwt.issuer-uri=https://127.0.0.1:9/oauth2/ausTEST",
    "spring.security.oauth2.resourceserver.jwt.audiences=api://orders"
})
@AutoConfigureMockMvc
class AuthzVariantsTest {

    @Autowired MockMvc mvc;
    @MockitoBean JwtDecoder jwtDecoder;

    void allowed(String path, JwtRequestPostProcessor who) throws Exception {
        mvc.perform(get(path).with(who)).andExpect(status().isOk()).andExpect(jsonPath("$.rule").exists());
    }

    void denied(String path, JwtRequestPostProcessor who) throws Exception {
        mvc.perform(get(path).with(who)).andExpect(status().isForbidden())
            .andExpect(header().string("WWW-Authenticate", containsString("insufficient_scope")));
    }

    @Test
    void scopeVersusPermission() throws Exception {
        allowed("/api/authz/scope", vishal());        // the CLIENT has the scope, even for Vishal
        denied("/api/authz/permission", vishal());    // but Vishal has no permission
        allowed("/api/authz/permission", elisha());
    }

    @Test
    void hasAnyAuthority() throws Exception {
        allowed("/api/authz/any", parth());
        allowed("/api/authz/any", abhi());
        denied("/api/authz/any", elisha());
    }

    @Test
    void andExpression() throws Exception {
        allowed("/api/authz/scope-and-permission", parth());
        denied("/api/authz/scope-and-permission", elisha());       // no permission
        denied("/api/authz/scope-and-permission", abhiMobile());   // no scope (and capped permissions)
    }

    @Test
    void orExpression() throws Exception {
        JwtRequestPostProcessor parthReadOnlyClient = token("parth.dubey@firstcitizens.com", List.of("openid", "orders:read"),
            List.of("orders:read", "orders:create"), List.of("Sales"));
        JwtRequestPostProcessor abhiReadOnlyClient = token("Abhi.Gummaraju@firstcitizens.com", List.of("openid", "orders:read"),
            List.of("orders:read", "orders:create", "orders:delete", "admin"), List.of("FC Admins"));
        allowed("/api/authz/scope-or-admin", elisha());               // left side: the token has SCOPE_orders:delete
        allowed("/api/authz/scope-or-admin", abhiReadOnlyClient);     // right side: no such scope, but PERM_admin
        denied("/api/authz/scope-or-admin", parthReadOnlyClient);     // neither
        denied("/api/authz/scope-or-admin", abhiMobile());            // neither (mobile caps permissions to orders:read)
    }

    @Test
    void rolesFromGroups() throws Exception {
        allowed("/api/authz/role", parth());
        allowed("/api/authz/role", abhiMobile());   // groups are NOT capped on the mobile client
        denied("/api/authz/role", elisha());
        allowed("/api/authz/secured", abhi());
        denied("/api/authz/secured", parth());
        allowed("/api/authz/roles-allowed", abhi());
        denied("/api/authz/roles-allowed", elisha());
    }

    @Test
    void templatedMetaAnnotation() throws Exception {
        mvc.perform(delete("/api/authz/orders/A-1001").with(abhi())).andExpect(status().isOk())
            .andExpect(jsonPath("$.wouldDelete").value("A-1001"));
        mvc.perform(delete("/api/authz/orders/A-1001").with(parth())).andExpect(status().isForbidden());
        mvc.perform(delete("/api/authz/orders/A-1001").with(abhiMobile())).andExpect(status().isForbidden());
    }

    @Test
    void plainMetaAnnotation() throws Exception {
        allowed("/api/authz/admin", abhi());
        denied("/api/authz/admin", parth());
        denied("/api/authz/admin", abhiMobile());   // FC Admin, but the mobile client caps permissions
    }

    @Test
    void noTokenIs401() throws Exception {
        mvc.perform(get("/api/authz/scope")).andExpect(status().isUnauthorized());
    }
}
