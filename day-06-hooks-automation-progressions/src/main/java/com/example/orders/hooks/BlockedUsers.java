package com.example.orders.hooks;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Step 13b: users whose Okta account was deactivated or suspended. An access token is a signed JWT that the API
 * checks locally, so Okta cannot "take it back": it stays valid until {@code exp}. This list closes that gap -
 * the event hook adds the user the moment Okta says "deactivate", and the API refuses them even with a valid token.
 *
 * In memory (a restart forgets it); a real service keeps it in its database or a shared cache. Entries are found by
 * login (the token's {@code sub} on a custom authorization server) and by the Okta user id, both case-insensitive.
 */
@Component
public class BlockedUsers {

    public record Entry(String login, String id, String since, String reason) {
    }

    private final Map<String, Entry> byKey = new ConcurrentHashMap<>();

    /** @return true if this is a new block (false if the user was already blocked). */
    public boolean block(String login, String id, String reason) {
        Entry e = new Entry(login, id, Instant.now().toString(), reason);
        boolean added = false;
        for (String k : keys(login, id)) added |= byKey.putIfAbsent(k, e) == null;
        return added;
    }

    /** @return true if the user was blocked. */
    public boolean unblock(String login, String id) {
        boolean removed = false;
        for (String k : keys(login, id)) removed |= byKey.remove(k) != null;
        return removed;
    }

    public boolean isBlocked(String loginOrId) {
        return loginOrId != null && byKey.containsKey(norm(loginOrId));
    }

    public List<Entry> list() {
        return byKey.values().stream().distinct().sorted(Comparator.comparing(Entry::since)).toList();
    }

    public void clear() {
        byKey.clear();
    }

    private static List<String> keys(String login, String id) {
        return java.util.stream.Stream.of(login, id).filter(s -> s != null && !s.isBlank()).map(BlockedUsers::norm).toList();
    }

    private static String norm(String s) {
        return s.trim().toLowerCase(Locale.ROOT);
    }
}
