package com.example.orders;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.OAuth2AuthenticatedPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Step 10: the principal here comes from Okta's introspection response, not from decoding the token. */
@RestController
public class IntrospectionController {

    @GetMapping("/introspect/orders")
    public Map<String, Object> introspected(@AuthenticationPrincipal OAuth2AuthenticatedPrincipal p) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("validatedBy", "Okta introspection only");
        body.put("caller", str(p.getAttribute("sub")));
        body.put("active", str(p.getAttribute("active")));
        body.put("permissions", str(p.getAttribute("permissions")));
        body.put("authorities", IntrospectionConfig.names(p.getAuthorities()));
        return body;
    }

    /**
     * Why not String.valueOf(p.getAttribute("sub")) directly? getAttribute is generic ({@code <A> A getAttribute}),
     * so javac picks the String.valueOf(char[]) overload and inserts a cast to char[]. Okta returns sub as a String,
     * active as a Boolean and permissions as a List, so that cast throws ClassCastException (HTTP 500).
     * Taking Object here pins the call to String.valueOf(Object). (Fixed in ../day05-resource-server too.)
     */
    static String str(Object value) {
        return String.valueOf(value);
    }
}
