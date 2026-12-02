package com.example.orders;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Step 11: the whole API as one allow/deny table. Every row is: method, path, who, expected status.
 * Uses spring-security-test's jwt() with the app's REAL claim mapping (DemoUsers -> OktaAuthorities), so a change
 * in SecurityConfig, an annotation or OrderGuard that alters who may do what turns a row red.
 *
 * Read a failing row as a sentence: "GET /api/authz/role as elisha should be 403".
 */
@SpringBootTest(properties = {
    "spring.security.oauth2.resourceserver.jwt.issuer-uri=https://127.0.0.1:9/oauth2/ausTEST",   // unreachable on purpose: no Okta call in tests
    "spring.security.oauth2.resourceserver.jwt.audiences=api://orders"
})
@AutoConfigureMockMvc
@DirtiesContext   // the POST/DELETE rows change the in-memory store
class AuthorizationMatrixTest {

    @Autowired MockMvc mvc;
    @MockitoBean JwtDecoder jwtDecoder;

    static final Map<String, JwtRequestPostProcessor> USERS = Map.of(
        "elisha", DemoUsers.elisha(),
        "parth", DemoUsers.parth(),
        "abhi", DemoUsers.abhi(),
        "shwetha", DemoUsers.shwetha(),
        "vishal", DemoUsers.vishal(),
        "abhiMobile", DemoUsers.abhiMobile(),
        // Elisha through a client that only asked for read: shows scope (client) vs permission (user)
        "elishaReadOnlyClient", DemoUsers.token("elisha.ebenezer@eeworx.dev", List.of("openid", "orders:read"),
            List.of("orders:read"), List.of("Everyone", "Customers")));

    static Stream<Arguments> matrix() {
        return Stream.of(
            // ---- Steps 04-06: /api/orders = scope (URL rule) AND permission (@PreAuthorize)
            Arguments.of("GET", "/api/orders", "elisha", 200),
            Arguments.of("GET", "/api/orders", "vishal", 403),
            Arguments.of("POST", "/api/orders", "elisha", 403),
            Arguments.of("POST", "/api/orders", "parth", 201),
            Arguments.of("POST", "/api/orders", "abhiMobile", 403),          // no orders:create scope on mobile
            Arguments.of("DELETE", "/api/orders/A-404", "parth", 403),
            Arguments.of("DELETE", "/api/orders/A-404", "elisha", 403),      // has the scope, not the permission
            Arguments.of("DELETE", "/api/orders/A-404", "abhi", 404),        // allowed; the order just doesn't exist
            Arguments.of("GET", "/api/orders", "elishaReadOnlyClient", 200),

            // ---- Step 06: @PreAuthorize variants, @Secured, @RolesAllowed
            Arguments.of("GET", "/api/authz/scope", "vishal", 200),
            Arguments.of("GET", "/api/authz/permission", "vishal", 403),
            Arguments.of("GET", "/api/authz/any", "parth", 200),
            Arguments.of("GET", "/api/authz/any", "elisha", 403),
            Arguments.of("GET", "/api/authz/scope-and-permission", "parth", 200),
            Arguments.of("GET", "/api/authz/scope-and-permission", "abhiMobile", 403),
            Arguments.of("GET", "/api/authz/scope-or-admin", "elisha", 200),
            Arguments.of("GET", "/api/authz/scope-or-admin", "elishaReadOnlyClient", 403),
            Arguments.of("GET", "/api/authz/role", "parth", 200),
            Arguments.of("GET", "/api/authz/role", "abhiMobile", 200),       // groups are not capped on mobile
            Arguments.of("GET", "/api/authz/role", "elisha", 403),
            Arguments.of("GET", "/api/authz/secured", "shwetha", 200),
            Arguments.of("GET", "/api/authz/secured", "parth", 403),
            Arguments.of("GET", "/api/authz/roles-allowed", "abhi", 200),
            Arguments.of("GET", "/api/authz/roles-allowed", "vishal", 403),

            // ---- Step 07: meta-annotations
            Arguments.of("DELETE", "/api/authz/orders/A-1001", "abhi", 200),
            Arguments.of("DELETE", "/api/authz/orders/A-1001", "parth", 403),
            Arguments.of("GET", "/api/authz/admin", "shwetha", 200),
            Arguments.of("GET", "/api/authz/admin", "abhiMobile", 403),

            // ---- Step 08: ownership
            Arguments.of("GET", "/api/authz/orders/A-1001", "elisha", 200),
            Arguments.of("GET", "/api/authz/orders/A-1001", "parth", 403),
            Arguments.of("GET", "/api/authz/orders/A-2001", "parth", 200),
            Arguments.of("GET", "/api/authz/orders/A-3002", "shwetha", 200),
            Arguments.of("GET", "/api/authz/orders/A-3002", "abhi", 200),     // admin
            Arguments.of("GET", "/api/authz/orders/A-3001", "abhiMobile", 200), // owner, even without PERM_admin
            Arguments.of("GET", "/api/authz/orders/A-3002", "abhiMobile", 403),
            Arguments.of("GET", "/api/authz/orders/NOPE", "abhi", 404),
            Arguments.of("GET", "/api/authz/orders/NOPE", "parth", 403),
            Arguments.of("GET", "/api/authz/orders/A-2001/post", "abhi", 200),
            Arguments.of("GET", "/api/authz/orders/A-2001/post", "elisha", 403),

            // ---- Step 09: whoami needs only a valid token
            Arguments.of("GET", "/whoami", "vishal", 200),
            Arguments.of("GET", "/healthz", "vishal", 200));
    }

    ResultActions call(String method, String path, JwtRequestPostProcessor who) throws Exception {
        MockHttpServletRequestBuilder req = switch (method) {
            case "POST" -> post(path).contentType(MediaType.APPLICATION_JSON).content("{\"item\":\"Pen\",\"total\":2.5}");
            case "DELETE" -> delete(path);
            default -> get(path);
        };
        return mvc.perform(who == null ? req : req.with(who));
    }

    @ParameterizedTest(name = "{0} {1} as {2} -> {3}")
    @MethodSource("matrix")
    void allowAndDeny(String method, String path, String who, int expected) throws Exception {
        ResultActions result = call(method, path, USERS.get(who)).andExpect(status().is(expected));
        if (expected == 403) {
            result.andExpect(header().string("WWW-Authenticate", containsString("insufficient_scope")));
        }
    }

    static Stream<Arguments> everyProtectedEndpoint() {
        return matrix().map(Arguments::get).filter(a -> !"/healthz".equals(a[1]))
            .map(a -> List.of(a[0], a[1])).distinct()   // one row per method + path
            .map(l -> Arguments.of(l.get(0), l.get(1)));
    }

    @ParameterizedTest(name = "{0} {1} without a token -> 401")
    @MethodSource("everyProtectedEndpoint")
    void noTokenIsAlways401(String method, String path) throws Exception {
        call(method, path, null).andExpect(status().isUnauthorized())
            .andExpect(header().string("WWW-Authenticate", containsString("Bearer")));
    }
}
