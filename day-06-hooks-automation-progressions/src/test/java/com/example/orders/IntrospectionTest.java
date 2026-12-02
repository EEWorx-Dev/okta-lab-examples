package com.example.orders;

import static com.example.orders.DemoUsers.elisha;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.opaqueToken;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DefaultOAuth2AuthenticatedPrincipal;
import org.springframework.security.oauth2.core.OAuth2AuthenticatedPrincipal;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.introspection.BadOpaqueTokenException;
import org.springframework.security.oauth2.server.resource.introspection.OpaqueTokenIntrospector;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Step 10: introspection. opaqueToken() supplies the principal; no call to Okta. */
@SpringBootTest(properties = {
    "spring.security.oauth2.resourceserver.jwt.issuer-uri=https://127.0.0.1:9/oauth2/ausTEST",
    "spring.security.oauth2.resourceserver.jwt.audiences=api://orders"
})
@AutoConfigureMockMvc
class IntrospectionTest {

    @Autowired MockMvc mvc;
    @MockitoBean JwtDecoder jwtDecoder;

    // Okta's introspection response: sub as String, active as Boolean, permissions as a list.
    // Before the str(Object) fix this combination was a ClassCastException -> 500.
    @Test
    void introspectedPrincipalWithStringBooleanAndListAttributes() throws Exception {
        mvc.perform(get("/introspect/orders").with(opaqueToken()
                .attributes(a -> { a.put("sub", "elisha.ebenezer@eeworx.dev"); a.put("active", true);
                                   a.put("permissions", List.of("orders:read")); })
                .authorities(new SimpleGrantedAuthority("SCOPE_orders:read"), new SimpleGrantedAuthority("PERM_orders:read"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.validatedBy").value("Okta introspection only"))
            .andExpect(jsonPath("$.caller").value("elisha.ebenezer@eeworx.dev"))
            .andExpect(jsonPath("$.active").value("true"))
            .andExpect(jsonPath("$.permissions").value("[orders:read]"));
    }

    @Test
    void introspectionNeedsTheReadScope() throws Exception {
        mvc.perform(get("/introspect/orders").with(opaqueToken()
                .authorities(new SimpleGrantedAuthority("SCOPE_openid"))))
            .andExpect(status().isForbidden());
    }

    @Test
    void notConfiguredMeans401AndJwtEndpointsStillWork() throws Exception {
        mvc.perform(get("/introspect/orders").header("Authorization", "Bearer some-token"))
            .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/orders").with(elisha())).andExpect(status().isOk());
    }

    static OAuth2AuthenticatedPrincipal oktaAnswer(Object aud) {
        return new DefaultOAuth2AuthenticatedPrincipal("elisha.ebenezer@eeworx.dev",
            Map.of("active", true, "aud", aud, "sub", "elisha.ebenezer@eeworx.dev",
                   "permissions", List.of("orders:read"), "groups", List.of("Customers")),
            List.of(new SimpleGrantedAuthority("SCOPE_orders:read")));
    }

    @Test
    void wrapperChecksAudienceAndAddsPermissionsAndRoles() {
        OpaqueTokenIntrospector forUs = IntrospectionConfig.withOktaRules(t -> oktaAnswer(List.of("api://orders")), "api://orders");
        assertThat(IntrospectionConfig.names(forUs.introspect("t").getAuthorities()))
            .containsExactly("PERM_orders:read", "ROLE_CUSTOMERS", "SCOPE_orders:read");

        OpaqueTokenIntrospector otherApi = IntrospectionConfig.withOktaRules(t -> oktaAnswer("api://default"), "api://orders");
        assertThatThrownBy(() -> otherApi.introspect("t")).isInstanceOf(BadOpaqueTokenException.class)
            .hasMessageContaining("audience");
    }
}
