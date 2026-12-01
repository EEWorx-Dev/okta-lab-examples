package com.example.orders.hooks;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

/**
 * Step 14: the "external system" the token hook asks. Here it's a CSV (login,tier) loaded once at startup;
 * in real life it would be a CRM, billing or entitlement service.
 *
 * The token hook has about 3 seconds in total, and the user is waiting on a sign-in screen meanwhile. So a real
 * lookup needs a short timeout and a cache, and a sensible answer when the system is down (here: the default tier).
 */
@Component
public class CustomerTierDirectory {

    private static final Logger log = LoggerFactory.getLogger(CustomerTierDirectory.class);
    private final Map<String, String> tiers = new ConcurrentHashMap<>();
    private final String defaultTier;

    public CustomerTierDirectory(ResourceLoader loader,
                                 @Value("${app.hooks.tiers-file:classpath:customer-tiers.csv}") String location,
                                 @Value("${app.hooks.default-tier:standard}") String defaultTier) throws IOException {
        this.defaultTier = defaultTier;
        Resource file = loader.getResource(location);
        try (BufferedReader in = new BufferedReader(new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
            in.lines().map(String::trim)
                .filter(l -> !l.isEmpty() && !l.startsWith("#") && !l.equalsIgnoreCase("login,tier"))
                .map(l -> l.split(",", 2)).filter(p -> p.length == 2)
                .forEach(p -> tiers.put(p[0].trim().toLowerCase(Locale.ROOT), p[1].trim()));
        }
        log.info("customer tiers: {} entries from {}", tiers.size(), location);
    }

    /** The tier for a login, if the external system knows the user. */
    public Optional<String> find(String login) {
        return login == null ? Optional.empty() : Optional.ofNullable(tiers.get(login.trim().toLowerCase(Locale.ROOT)));
    }

    public String tierFor(String login) {
        return find(login).orElse(defaultTier);
    }
}
