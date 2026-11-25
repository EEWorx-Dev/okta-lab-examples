package com.example.samlsp;

import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.saml2.provider.service.authentication.Saml2AuthenticatedPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

@Controller
public class HomeController {

    private final String configuredBaseUrl;
    private final String configuredEntityId;
    private final boolean idpConfigured;
    private final boolean sloEnabled;

    public HomeController(@Value("${app.base-url:}") String configuredBaseUrl,
                          @Value("${app.entity-id:}") String configuredEntityId,
                          boolean idpConfigured,
                          @Value("${app.sp.key-file:}") String spKeyFile) {
        this.configuredBaseUrl = configuredBaseUrl;
        this.configuredEntityId = configuredEntityId;
        this.idpConfigured = idpConfigured;
        this.sloEnabled = StringUtils.hasText(spKeyFile);
    }

    @GetMapping("/healthz")
    @ResponseBody
    public Map<String, Object> health() {
        return Map.of(
                "status", "ok",
                "app", "saml-sp-spring",
                "idpConfigured", idpConfigured);
    }

    @GetMapping("/")
    public String home(HttpServletRequest request,
                       @AuthenticationPrincipal Saml2AuthenticatedPrincipal principal,
                       @RequestParam(value = "error", required = false) String error,
                       Model model) {
        String base = baseUrl(request);
        String entityId = StringUtils.hasText(configuredEntityId) ? configuredEntityId : base + SecurityConfig.METADATA_PATH;
        model.addAttribute("acs", base + SecurityConfig.ACS_PATH);
        model.addAttribute("entityId", entityId);
        model.addAttribute("slo", base + SecurityConfig.SLO_PATH);
        model.addAttribute("metadata", base + SecurityConfig.METADATA_PATH);
        model.addAttribute("idpConfigured", idpConfigured);
        model.addAttribute("sloEnabled", sloEnabled);
        model.addAttribute("signedIn", principal != null);
        model.addAttribute("nameId", principal != null ? principal.getName() : null);
        model.addAttribute("error", error);
        return "home";
    }

    @GetMapping("/profile")
    public String profile(@AuthenticationPrincipal Saml2AuthenticatedPrincipal principal, Model model) {
        Map<String, List<Object>> attributes = principal.getAttributes() == null
                ? Map.of() : new LinkedHashMap<>(principal.getAttributes());
        List<Object> groups = firstAttribute(attributes, "groups", "Groups", "group", "memberOf",
                "http://schemas.xmlsoap.org/claims/Group",
                "http://schemas.microsoft.com/ws/2008/06/identity/claims/groups");
        // Join attribute values in Java so the template does not depend on Thymeleaf extras.
        Map<String, String> attributeText = new LinkedHashMap<>();
        attributes.forEach((k, v) -> attributeText.put(k, String.join(", ", v.stream().map(String::valueOf).toList())));
        model.addAttribute("nameId", principal.getName());
        model.addAttribute("sessionIndexes", principal.getSessionIndexes());
        model.addAttribute("attributes", attributeText);
        model.addAttribute("groups", groups);
        return "profile";
    }

    private String baseUrl(HttpServletRequest request) {
        if (StringUtils.hasText(configuredBaseUrl)) {
            return configuredBaseUrl.replaceAll("/+$", "");
        }
        return request.getScheme() + "://" + request.getServerName()
                + defaultPortSuffix(request.getScheme(), request.getServerPort());
    }

    private static String defaultPortSuffix(String scheme, int port) {
        boolean defaultPort = ("http".equals(scheme) && port == 80) || ("https".equals(scheme) && port == 443) || port < 0;
        return defaultPort ? "" : ":" + port;
    }

    private static List<Object> firstAttribute(Map<String, List<Object>> attributes, String... names) {
        for (String name : names) {
            List<Object> values = attributes.get(name);
            if (values != null && !values.isEmpty()) {
                return values;
            }
            for (Map.Entry<String, List<Object>> e : attributes.entrySet()) {
                if (e.getKey() != null && e.getKey().equalsIgnoreCase(name)
                        && e.getValue() != null && !e.getValue().isEmpty()) {
                    return e.getValue();
                }
            }
        }
        return List.of();
    }
}
