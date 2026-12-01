package com.example.orders;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

/** Step 05: plain unit test of the claim -> authority mapping. No Spring context, no Okta. */
class OktaAuthoritiesTest {

    static List<String> authorities(Jwt jwt) {
        return OktaAuthorities.jwtConverter().convert(jwt).getAuthorities().stream().map(GrantedAuthority::getAuthority).toList();
    }

    static Jwt.Builder token() {
        return Jwt.withTokenValue("t").header("alg", "RS256").issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(300))
            .subject("Abhi.Gummaraju@firstcitizens.com");
    }

    @Test
    void mapsScpPermissionsAndGroups() {
        Jwt jwt = token().claim("scp", List.of("openid", "orders:read"))
            .claim("permissions", List.of("orders:read", "orders:delete", "admin"))
            .claim("groups", List.of("Everyone", "FC Admins")).build();
        // Spring Security 7 also adds FACTOR_BEARER: "this caller authenticated with a bearer token"
        assertThat(authorities(jwt)).containsExactlyInAnyOrder(
            "SCOPE_openid", "SCOPE_orders:read",
            "PERM_orders:read", "PERM_orders:delete", "PERM_admin",
            "ROLE_EVERYONE", "ROLE_FC_ADMINS", "FACTOR_BEARER");
        assertThat(OktaAuthorities.jwtConverter().convert(jwt).getName()).isEqualTo("Abhi.Gummaraju@firstcitizens.com");
    }

    @Test
    void acceptsSpaceSeparatedScopeAndMissingClaims() {
        Jwt jwt = token().claim("scope", "openid orders:read").build();
        assertThat(authorities(jwt)).containsExactlyInAnyOrder("SCOPE_openid", "SCOPE_orders:read", "FACTOR_BEARER");
    }

    @Test
    void groupNamesBecomeRoleNames() {
        assertThat(OktaAuthorities.roles(List.of("Sales", "FC Admins", " customers ", "Ops-Team (EU)")))
            .extracting(GrantedAuthority::getAuthority)
            .containsExactly("ROLE_SALES", "ROLE_FC_ADMINS", "ROLE_CUSTOMERS", "ROLE_OPS_TEAM_EU");
    }
}
