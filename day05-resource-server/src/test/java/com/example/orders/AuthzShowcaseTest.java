package com.example.orders;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.opaqueToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Allow / deny matrix for every /api/authz variant, using spring-security-test's jwt() post-processor
 * and the app's REAL claim -> authority mapping (OrdersApiApplication.jwtConverter()). No Okta calls.
 * Demo users mirror the trainer org (Day 5 walkthrough): Elisha = Customers, Parth = Sales,
 * Abhi = FC Admins, Abhi on the mobile client (permissions capped to orders:read), Vishal = no orders group.
 */
@SpringBootTest(properties = {
    "okta.oauth2.issuer=https://127.0.0.1:9/oauth2/ausTEST",   // unreachable on purpose: no Okta call in tests
    "okta.oauth2.audience=api://orders"
})
@AutoConfigureMockMvc
class AuthzShowcaseTest {

    @Autowired MockMvc mvc;
    @MockitoBean JwtDecoder jwtDecoder;   // never used by jwt(); stops any lookup of the issuer

    static final List<String> WEB_SCOPES = List.of("openid", "profile", "email", "orders:read", "offline_access");

    static JwtRequestPostProcessor user(String sub, List<String> scp, List<String> permissions, List<String> groups) {
        return jwt().jwt(j -> {
                j.claims(c -> c.remove("scope"));   // jwt() adds scope=read by default; Okta access tokens use scp
                j.subject(sub).claim("scp", scp).claim("groups", groups).claim("cid", "0oaTEST");
                if (permissions != null) j.claim("permissions", permissions);
            })
            .authorities((Jwt t) -> new ArrayList<GrantedAuthority>(OrdersApiApplication.jwtConverter().convert(t).getAuthorities()));
    }

    static final Map<String, JwtRequestPostProcessor> USERS = Map.of(
        "elisha", user("elisha.ebenezer@eeworx.dev", WEB_SCOPES, List.of("orders:read"), List.of("Everyone", "Customers")),
        "elishaDeleteScope", user("elisha.ebenezer@eeworx.dev",
            List.of("openid", "orders:read", "orders:delete"), List.of("orders:read"), List.of("Everyone", "Customers")),
        "parth", user("parth.dubey@firstcitizens.com", WEB_SCOPES, List.of("orders:read", "orders:create"), List.of("Everyone", "Sales")),
        "abhi", user("Abhi.Gummaraju@firstcitizens.com", WEB_SCOPES,
            List.of("orders:read", "orders:create", "orders:delete", "admin"), List.of("Everyone", "FC Admins")),
        "abhiMobile", user("Abhi.Gummaraju@firstcitizens.com",
            List.of("openid", "profile", "email", "offline_access", "orders:read"), List.of("orders:read"), List.of("Everyone", "FC Admins")),
        "vishal", user("vishal@example.com", WEB_SCOPES, null, List.of("Everyone")));

    static Stream<Arguments> matrix() {
        // method, path, user, expected status, (for 403) authority the error must name
        return Stream.of(
            Arguments.of("GET", "/api/authz/scope", "elisha", 200, null),
            Arguments.of("GET", "/api/authz/scope", "vishal", 200, null),
            Arguments.of("GET", "/api/authz/scope", "abhiMobile", 200, null),

            Arguments.of("GET", "/api/authz/permission", "elisha", 200, null),
            Arguments.of("GET", "/api/authz/permission", "vishal", 403, "PERM_orders:read"),

            Arguments.of("GET", "/api/authz/any", "parth", 200, null),
            Arguments.of("GET", "/api/authz/any", "abhi", 200, null),
            Arguments.of("GET", "/api/authz/any", "elisha", 403, "PERM_orders:create"),

            Arguments.of("GET", "/api/authz/scope-and-permission", "parth", 200, null),
            Arguments.of("GET", "/api/authz/scope-and-permission", "elisha", 403, "PERM_orders:create"),
            Arguments.of("GET", "/api/authz/scope-and-permission", "abhiMobile", 403, "PERM_orders:create"),

            Arguments.of("GET", "/api/authz/scope-or-admin", "abhi", 200, null),
            Arguments.of("GET", "/api/authz/scope-or-admin", "elishaDeleteScope", 200, null),
            Arguments.of("GET", "/api/authz/scope-or-admin", "parth", 403, "PERM_admin"),

            Arguments.of("GET", "/api/authz/role", "parth", 200, null),
            Arguments.of("GET", "/api/authz/role", "abhi", 200, null),
            Arguments.of("GET", "/api/authz/role", "abhiMobile", 200, null),   // groups are NOT capped on mobile
            Arguments.of("GET", "/api/authz/role", "elisha", 403, "ROLE_SALES"),

            Arguments.of("DELETE", "/api/authz/orders/A-1001", "abhi", 200, null),
            Arguments.of("DELETE", "/api/authz/orders/A-1001", "parth", 403, "PERM_orders:delete"),
            Arguments.of("DELETE", "/api/authz/orders/A-1001", "abhiMobile", 403, "PERM_orders:delete"),

            Arguments.of("GET", "/api/authz/admin", "abhi", 200, null),
            Arguments.of("GET", "/api/authz/admin", "parth", 403, "PERM_admin"),

            Arguments.of("GET", "/api/authz/orders/A-1001", "elisha", 200, null),
            Arguments.of("GET", "/api/authz/orders/A-1001", "abhi", 200, null),
            Arguments.of("GET", "/api/authz/orders/A-1001", "parth", 403, "belongs to elisha.ebenezer@eeworx.dev"),
            Arguments.of("GET", "/api/authz/orders/A-1001", "abhiMobile", 403, "no PERM_admin"),
            Arguments.of("GET", "/api/authz/orders/NOPE", "abhi", 404, null),

            Arguments.of("GET", "/api/authz/orders/A-2001/post", "parth", 200, null),
            Arguments.of("GET", "/api/authz/orders/A-2001/post", "abhi", 200, null),
            Arguments.of("GET", "/api/authz/orders/A-2001/post", "elisha", 403, "PERM_admin"),

            Arguments.of("GET", "/api/authz/secured", "abhi", 200, null),
            Arguments.of("GET", "/api/authz/secured", "parth", 403, "ROLE_FC_ADMINS"),
            Arguments.of("GET", "/api/authz/roles-allowed", "abhi", 200, null),
            Arguments.of("GET", "/api/authz/roles-allowed", "elisha", 403, "ROLE_FC_ADMINS"),

            Arguments.of("GET", "/api/authz/whoami", "vishal", 200, null),
            Arguments.of("GET", "/api/authz", "elisha", 200, null));
    }

    @ParameterizedTest(name = "{0} {1} as {2} -> {3}")
    @MethodSource("matrix")
    void allowAndDeny(String method, String path, String who, int expected, String mustName) throws Exception {
        MockHttpServletRequestBuilder req = "DELETE".equals(method) ? delete(path).with(csrf()) : get(path);
        var result = mvc.perform(req.with(USERS.get(who))).andExpect(status().is(expected));
        if (expected == 403) {
            result.andExpect(jsonPath("$.error").value("insufficient_scope"))
                  .andExpect(jsonPath("$.error_description").value(containsString(mustName)))
                  .andExpect(header().string("WWW-Authenticate", containsString("insufficient_scope")));
        }
    }

    @Test
    void postFilterReturnsOnlyYourOrders() throws Exception {
        mvc.perform(get("/api/authz/orders").with(USERS.get("elisha"))).andExpect(status().isOk())
            .andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].id").value("A-1001"));
        mvc.perform(get("/api/authz/orders").with(USERS.get("parth"))).andExpect(status().isOk())
            .andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].id").value("A-2001"));
        mvc.perform(get("/api/authz/orders").with(USERS.get("abhi"))).andExpect(status().isOk())
            .andExpect(jsonPath("$", hasSize(4)));
        mvc.perform(get("/api/authz/orders").with(USERS.get("vishal"))).andExpect(status().isForbidden())
            .andExpect(jsonPath("$.missing", hasItem("PERM_orders:read")));
    }

    @Test
    void whoamiShowsScopesPermissionsAndRoles() throws Exception {
        mvc.perform(get("/api/authz/whoami").with(USERS.get("abhi"))).andExpect(status().isOk())
            .andExpect(jsonPath("$.name").value("Abhi.Gummaraju@firstcitizens.com"))
            .andExpect(jsonPath("$.scopes", hasItem("SCOPE_orders:read")))
            .andExpect(jsonPath("$.permissions", hasItem("PERM_orders:delete")))
            .andExpect(jsonPath("$.roles", hasItem("ROLE_FC_ADMINS")));
    }

    @Test
    void noTokenIs401() throws Exception {
        mvc.perform(get("/api/authz/whoami")).andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error").value("invalid_token"));
    }

    // v1.8.1 regression: Okta introspection returns sub as String, active as Boolean, permissions as a list.
    // String.valueOf(p.getAttribute(..)) used to bind to valueOf(char[]) -> ClassCastException -> 500.
    @Test
    void introspectedEndpointHandlesStringBooleanAndListAttributes() throws Exception {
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

    // ---- Regression: the existing Day 5 endpoints behave exactly as before ----

    @Test
    void existingEndpointsUnchanged() throws Exception {
        mvc.perform(get("/healthz")).andExpect(status().isOk());
        mvc.perform(get("/api/orders").with(USERS.get("elisha"))).andExpect(status().isOk())
            .andExpect(jsonPath("$.validatedBy").value("local JWT (signature, iss, aud, exp)"));
        mvc.perform(get("/api/orders").with(USERS.get("vishal"))).andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error_description").value(containsString("Missing authority PERM_orders:read")));
        // Without SCOPE_orders:read the URL rule in the filter chain still answers 403 before method security.
        mvc.perform(get("/api/orders").with(user("x@example.com", List.of("openid"), List.of("orders:read"), List.of())))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error_description").value(containsString("Missing authority SCOPE_orders:read")));
    }
}
