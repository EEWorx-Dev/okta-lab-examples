package com.example.orders.hooks;

import java.util.List;

/**
 * Step 13: the parts of an Okta event hook delivery this app reads. Unknown JSON fields are ignored
 * (Spring Boot's default), so new fields Okta adds later don't break parsing.
 *
 * <pre>
 * { "eventType": "com.okta.event_hook", "eventId": "b5a1...",            <- one id per DELIVERY
 *   "data": { "events": [ { "uuid": "4f9a...",                            <- one id per EVENT (System Log eventId)
 *                           "eventType": "user.lifecycle.create", "published": "...",
 *                           "actor": {...}, "target": [ {"type": "User", "alternateId": "jd-hook.tester@..."} ],
 *                           "outcome": {"result": "SUCCESS"} } ] } }
 * </pre>
 */
public record EventHookPayload(String eventType, String eventId, String eventTime, Data data) {

    public record Data(List<Event> events) {
    }

    public record Event(String uuid, String published, String eventType, String displayMessage,
                        Actor actor, List<Actor> target, Outcome outcome) {
    }

    public record Actor(String id, String type, String alternateId, String displayName) {
    }

    public record Outcome(String result, String reason) {
    }

    public List<Event> events() {
        return data == null || data.events() == null ? List.of() : data.events();
    }
}
