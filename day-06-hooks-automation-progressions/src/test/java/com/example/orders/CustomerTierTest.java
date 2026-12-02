package com.example.orders;

import static com.example.orders.DemoUsers.ALL_SCOPES;
import static com.example.orders.DemoUsers.token;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;

/**
 * Step 15: POST /api/orders/express needs PERM_orders:create (Okta groups) AND customerTier gold/platinum
 * (token inline hook). Tiers as in customer-tiers.csv: Parth gold, Elisha gold, Abhi standard, Shwetha platinum.
 */
@SpringBootTest(properties = {
    "spring.security.oauth2.resourceserver.jwt.issuer-uri=https://127.0.0.1:9/oauth2/ausTEST",
    "spring.security.oauth2.resourceserver.jwt.audiences=api://orders"
})
@AutoConfigureMockMvc
@DirtiesContext
class CustomerTierTest {

    static final List<String> SALES = List.of("orders:read", "orders:create");
    static final List<String> ADMIN = List.of("orders:read", "orders:create", "orders:delete", "admin");

    @Autowired MockMvc mvc;
    @MockitoBean JwtDecoder jwtDecoder;

    static JwtRequestPostProcessor parth(String tier) {
        return token("parth.dubey@firstcitizens.com", ALL_SCOPES, SALES, List.of("Everyone", "Sales"), tier);
    }

    static MockHttpServletRequestBuilder express() {
        return post("/api/orders/express").contentType(MediaType.APPLICATION_JSON).content("{\"item\":\"YubiKey 5C\",\"total\":55}");
    }

    @Test
    void goldWithCreatePermissionMayOrderExpress() throws Exception {
        mvc.perform(express().with(parth("gold"))).andExpect(status().isCreated())
            .andExpect(jsonPath("$.item").value("[express] YubiKey 5C"))
            .andExpect(jsonPath("$.createdBy").value("parth.dubey@firstcitizens.com"));
        mvc.perform(express().with(token("Shwetha.Doddahanumaiah@firstcitizens.com", ALL_SCOPES, ADMIN,
            List.of("Everyone", "FC Admins"), "platinum"))).andExpect(status().isCreated());
    }

    @Test
    void standardTierIsForbiddenEvenForAnAdmin() throws Exception {
        mvc.perform(express().with(token("Abhi.Gummaraju@firstcitizens.com", ALL_SCOPES, ADMIN,
            List.of("Everyone", "FC Admins"), "standard"))).andExpect(status().isForbidden());
    }

    @Test
    void goldWithoutTheCreatePermissionIsForbidden() throws Exception {
        mvc.perform(express().with(token("elisha.ebenezer@eeworx.dev", ALL_SCOPES, List.of("orders:read"),
            List.of("Everyone", "Customers"), "gold"))).andExpect(status().isForbidden());
    }

    @Test
    void noClaimMeansNoExpressFailClosed() throws Exception {
        // the hook was down when the token was minted: Okta issued it without customerTier
        mvc.perform(express().with(parth(null))).andExpect(status().isForbidden());
    }

    @Test
    void theScopeRuleStillComesFirst() throws Exception {
        mvc.perform(express().with(token("parth.dubey@firstcitizens.com", List.of("openid", "orders:read"), SALES,
            List.of("Sales"), "gold"))).andExpect(status().isForbidden());
        mvc.perform(express()).andExpect(status().isUnauthorized());
    }

    @Test
    void ordinaryOrdersDoNotCareAboutTheTier() throws Exception {
        mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content("{\"item\":\"Pen\",\"total\":2}")
            .with(parth(null))).andExpect(status().isCreated());
    }

    @Test
    void whoamiShowsTheTier() throws Exception {
        mvc.perform(get("/whoami").with(parth("gold"))).andExpect(status().isOk())
            .andExpect(jsonPath("$.tier", contains("TIER_gold")))
            .andExpect(jsonPath("$.claims.customerTier").value("gold"));
    }

    @Test
    void tierMapping() {
        assertThat(OktaAuthorities.tier(" Gold ")).extracting(GrantedAuthority::getAuthority).containsExactly("TIER_gold");
        assertThat(OktaAuthorities.tier(null)).isEmpty();
        assertThat(OktaAuthorities.tier("")).isEmpty();
        assertThat(OktaAuthorities.tier("gold' or true")).isEmpty();   // only simple names become authorities
    }
}
