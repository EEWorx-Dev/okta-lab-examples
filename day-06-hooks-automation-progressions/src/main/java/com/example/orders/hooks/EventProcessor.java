package com.example.orders.hooks;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Step 13: what the app does with each event, safely under AT-LEAST-ONCE delivery.
 *
 * Okta retries a delivery once if your endpoint is slow or fails, and a delivery can also be replayed (by Okta, a
 * proxy, or an attacker who captured one). So each event's {@code uuid} (its System Log eventId) is remembered and a
 * second copy is skipped: processing is IDEMPOTENT. The memory is bounded (the newest 10,000 ids) and in-process;
 * a real service would keep the ids in its database with a unique constraint, next to the side effect.
 */
@Component
public class EventProcessor {

    /** Outcome of one event, also shown by GET /api/hooks/events. */
    public record Handled(String uuid, String eventType, String published, String targets, String outcome) {
    }

    public record Result(int processed, int duplicates, int skipped) {
    }

    private static final Logger log = LoggerFactory.getLogger(EventProcessor.class);
    private static final int MAX_IDS = 10_000;

    private final String prefix;
    private final BlockedUsers blocked;
    private final CustomerTierDirectory tiers;
    private final String newUserTier;
    private final Set<String> seen = Collections.newSetFromMap(new LinkedHashMap<>(16, 0.75f, false) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
            return size() > MAX_IDS;
        }
    });
    private final Deque<Handled> recent = new ArrayDeque<>();

    public EventProcessor(@Value("${app.hooks.lab-prefix:}") String prefix, BlockedUsers blocked,
                          CustomerTierDirectory tiers, @Value("${app.hooks.new-user-tier:silver}") String newUserTier) {
        this.prefix = prefix.trim().toLowerCase();
        this.blocked = blocked;
        this.tiers = tiers;
        this.newUserTier = newUserTier;
    }

    public synchronized Result process(EventHookPayload delivery) {
        int processed = 0, duplicates = 0, skipped = 0;
        for (EventHookPayload.Event ev : delivery.events()) {
            String targets = ev.target() == null ? "" : ev.target().stream().filter(Objects::nonNull)
                .map(EventHookPayload.Actor::alternateId).filter(Objects::nonNull).collect(Collectors.joining(", "));
            if (ev.uuid() == null || !seen.add(ev.uuid())) {   // add() is false when the id is already there
                duplicates++;
                log.info("duplicate {} {} ignored (delivery {})", ev.eventType(), ev.uuid(), delivery.eventId());
                remember(new Handled(ev.uuid(), ev.eventType(), ev.published(), targets, "duplicate"));
                continue;
            }
            if (!prefix.isEmpty() && !targets.toLowerCase().contains(prefix + "-")) {
                skipped++;
                log.info("skipped {} (not {}-*)", ev.eventType(), prefix);
                remember(new Handled(ev.uuid(), ev.eventType(), ev.published(), targets, "skipped"));
                continue;
            }
            processed++;
            String outcome = act(ev);
            log.info("{} {} -> {}: {} (eventId {})", ev.published(), ev.eventType(), targets, outcome, ev.uuid());
            remember(new Handled(ev.uuid(), ev.eventType(), ev.published(), targets, outcome));
        }
        return new Result(processed, duplicates, skipped);
    }

    /**
     * Step 13b: the real work. Offboarding closes the gap that tokens cannot be recalled (BlockedUsers + the API's
     * BlockedUserFilter); onboarding gives the new user a tier record so the token hook can issue it.
     * Only events that SUCCEEDED in Okta count, and only their User targets.
     */
    private String act(EventHookPayload.Event ev) {
        String type = ev.eventType() == null ? "" : ev.eventType();
        boolean offboard = type.equals("user.lifecycle.deactivate") || type.equals("user.lifecycle.suspend");
        boolean back = type.equals("user.lifecycle.activate") || type.equals("user.lifecycle.reactivate")
            || type.equals("user.lifecycle.unsuspend");
        boolean create = type.equals("user.lifecycle.create");
        if (!offboard && !back && !create) return "processed";
        if (ev.outcome() != null && ev.outcome().result() != null && !"SUCCESS".equalsIgnoreCase(ev.outcome().result())) {
            return "ignored (" + ev.outcome().result() + ")";
        }
        List<EventHookPayload.Actor> users = ev.target() == null ? List.of() : ev.target().stream()
            .filter(t -> t != null && (t.type() == null || "User".equalsIgnoreCase(t.type()))).toList();
        if (users.isEmpty()) return "processed";
        boolean changed = false;
        for (EventHookPayload.Actor u : users) {
            if (offboard) changed |= blocked.block(u.alternateId(), u.id(), type);
            else if (back) changed |= blocked.unblock(u.alternateId(), u.id());
            else changed |= tiers.provisionIfAbsent(u.alternateId(), newUserTier);
        }
        if (offboard) return changed ? "blocked" : "already-blocked";
        if (back) return changed ? "unblocked" : "was-not-blocked";
        return changed ? "provisioned" : "already-provisioned";
    }

    public synchronized List<Handled> recent() {
        return new ArrayList<>(recent);
    }

    /** For tests: forget everything. */
    public synchronized void clear() {
        seen.clear();
        recent.clear();
    }

    private void remember(Handled h) {
        recent.addFirst(h);
        while (recent.size() > 50) recent.removeLast();
    }
}
