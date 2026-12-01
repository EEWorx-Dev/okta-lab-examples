package com.example.orders.hooks;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Step 14: an Okta TOKEN INLINE HOOK (Lab 6.3). Okta calls it WHILE minting tokens, after the access policy rule
 * that names the hook matches, and waits for the answer (about 3 seconds at most). The answer is a list of
 * commands: JSON Patch operations on the tokens Okta is about to sign.
 *
 * <pre>
 * Okta -> POST /okta/token   {"eventType":"com.okta.oauth2.tokens.transform",
 *                             "data":{"context":{"user":{"profile":{"login":"parth..."}}},
 *                                     "identity":{"claims":{...}},     <- only when an ID token is minted (openid)
 *                                     "access":{"claims":{...}}}}
 * app  -> 200 {"commands":[{"type":"com.okta.access.patch",
 *                           "value":[{"op":"add","path":"/claims/customerTier","value":"gold"}]}, ...]}
 * </pre>
 *
 * The secret check is the same HookSecretFilter as the event hook (same /okta/** chain). If this hook fails or is
 * too slow, Okta still issues the tokens, just WITHOUT customerTier, and logs an inline_hook failure in the
 * System Log. So an API must treat a missing claim as "not allowed" (Step 15), never as "allowed".
 *
 * The claim name customerTier matches the Node sample ../day06-token-hook and the participant guide.
 */
@RestController
public class TokenHookController {

    public static final String CLAIM = "customerTier";
    private static final Logger log = LoggerFactory.getLogger(TokenHookController.class);

    /** The parts of the request this hook reads. */
    public record TokenHookRequest(String eventType, String eventId, Data data) {
        public record Data(Context context, Token identity, Token access) {
        }

        public record Context(User user) {
        }

        public record User(String id, Map<String, Object> profile) {
        }

        public record Token(Map<String, Object> claims) {
        }
    }

    private final CustomerTierDirectory directory;

    public TokenHookController(CustomerTierDirectory directory) {
        this.directory = directory;
    }

    @PostMapping("/okta/token")
    public Map<String, Object> transform(@RequestBody TokenHookRequest req) {
        long started = System.nanoTime();
        TokenHookRequest.Data data = req.data();
        String login = login(data);
        String tier = directory.tierFor(login);

        List<Map<String, Object>> commands = new ArrayList<>();
        // "add" creates the claim; Okta rejects "add" for a claim that already exists (use "replace" then).
        commands.add(patch("com.okta.access.patch", tier));
        if (data != null && data.identity() != null) {   // an ID token is only minted when scope openid was asked for
            commands.add(patch("com.okta.identity.patch", tier));
        }
        log.info("token hook for {}: {}={} ({} ms)", login, CLAIM, tier, (System.nanoTime() - started) / 1_000_000);
        return Map.of("commands", commands);
    }

    /** Same lookup order as Okta's guide and the Node sample: preferred_username, then profile login, then sub. */
    static String login(TokenHookRequest.Data data) {
        if (data == null) return null;
        Object v = data.identity() == null || data.identity().claims() == null ? null : data.identity().claims().get("preferred_username");
        if (v == null && data.context() != null && data.context().user() != null && data.context().user().profile() != null) {
            v = data.context().user().profile().get("login");
        }
        if (v == null && data.access() != null && data.access().claims() != null) v = data.access().claims().get("sub");
        return v == null ? null : String.valueOf(v);
    }

    private static Map<String, Object> patch(String type, String tier) {
        return Map.of("type", type, "value", List.of(Map.of("op", "add", "path", "/claims/" + CLAIM, "value", tier)));
    }
}
