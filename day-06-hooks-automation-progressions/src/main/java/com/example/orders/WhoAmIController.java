package com.example.orders;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Step 09: GET /whoami shows what the API sees for the current token: who, which authorities (grouped by
 * prefix), and the token claims that drive them. Handy while debugging Okta claims from the SPA.
 */
@RestController
public class WhoAmIController {

    @GetMapping("/whoami")
    public Map<String, Object> whoami(JwtAuthenticationToken auth) {
        List<String> all = auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).sorted().toList();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", auth.getName());
        body.put("scopes", all.stream().filter(a -> a.startsWith("SCOPE_")).toList());
        body.put("permissions", all.stream().filter(a -> a.startsWith("PERM_")).toList());
        body.put("roles", all.stream().filter(a -> a.startsWith("ROLE_")).toList());
        body.put("tier", all.stream().filter(a -> a.startsWith("TIER_")).toList());   // Step 15
        body.put("authorities", all);
        Map<String, Object> claims = new LinkedHashMap<>();
        for (String c : List.of("iss", "aud", "cid", "uid", "scp", "permissions", "groups", "customerTier", "exp")) {
            Object v = auth.getToken().getClaims().get(c);
            if (v != null) claims.put(c, String.valueOf(v));
        }
        body.put("claims", claims);
        return body;
    }
}
