package com.example.orders.hooks;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Step 13b: the "external system" that knows each customer's tier (think CRM or billing), in memory for now.
 * Onboarding writes here: when Okta says a user was created, the event hook adds a default record if there is none.
 * Step 14 loads a seed CSV into this same store and makes the token inline hook read it, so a new user's first
 * access token already carries a tier.
 */
@Component
public class CustomerTierDirectory {

    private final Map<String, String> tiers = new ConcurrentHashMap<>();
    private final String defaultTier;

    public CustomerTierDirectory(@Value("${app.hooks.default-tier:standard}") String defaultTier) {
        this.defaultTier = defaultTier;
    }

    /** The tier for a login, if the external system knows the user. */
    public Optional<String> find(String login) {
        return login == null ? Optional.empty() : Optional.ofNullable(tiers.get(key(login)));
    }

    public String tierFor(String login) {
        return find(login).orElse(defaultTier);
    }

    /** @return true if a record was created, false if the user already had one (an existing tier is never overwritten). */
    public boolean provisionIfAbsent(String login, String tier) {
        if (login == null || login.isBlank()) return false;
        return tiers.putIfAbsent(key(login), tier) == null;
    }

    private static String key(String login) {
        return login.trim().toLowerCase(Locale.ROOT);
    }
}
