package com.example.orders.hooks;

import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Step 12: an Okta event hook endpoint (Lab 6.2).
 *
 * <ol>
 *   <li><b>One-time verification.</b> When you click Verify on the hook in the Admin Console, Okta sends
 *       {@code GET /okta/events} with the header {@code X-Okta-Verification-Challenge: <random value>}.
 *       The endpoint must answer {@code 200} with {@code {"verification": "<the same value>"}} as JSON.
 *       This proves you control the URL; Okta won't deliver events to an unverified hook.</li>
 *   <li><b>Delivery.</b> Every event is then POSTed here. Acknowledge with {@code 200} quickly (Okta waits about
 *       3 seconds, then retries once), so do the real work after answering.</li>
 * </ol>
 *
 * See the handout handouts/pkce-event-hooks for why the challenge exists and what it does NOT protect against.
 */
@RestController
public class EventHookController {

    static final String CHALLENGE_HEADER = "X-Okta-Verification-Challenge";
    private static final Logger log = LoggerFactory.getLogger(EventHookController.class);

    /** Echo the challenge. Header names are case-insensitive, so x-okta-verification-challenge works too. */
    @GetMapping("/okta/events")
    public ResponseEntity<Map<String, String>> verify(@RequestHeader(name = CHALLENGE_HEADER, required = false) String challenge) {
        if (challenge == null || challenge.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "missing " + CHALLENGE_HEADER + " header"));
        }
        log.info("event hook verification challenge answered");
        return ResponseEntity.ok(Map.of("verification", challenge));
    }

    /** Step 12: acknowledge and count. Step 13 checks the secret, parses the events and skips replays. */
    @PostMapping("/okta/events")
    public ResponseEntity<Void> receive(@RequestBody Map<String, Object> body) {
        Object data = body.get("data");
        Object events = data instanceof Map<?, ?> m ? m.get("events") : null;
        log.info("event hook delivery {} with {} event(s)", body.get("eventId"), events instanceof List<?> l ? l.size() : 0);
        return ResponseEntity.ok().build();
    }
}
