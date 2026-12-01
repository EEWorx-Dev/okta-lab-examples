package com.example.orders.hooks;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Step 13: the shared secret Okta sends with every hook call (event hooks AND inline hooks, including the
 * verification GET). In the hook's settings: Authentication field = "authorization", Authentication secret =
 * the full value, e.g. "Basic 3f9c...". Okta sends it back verbatim, so compare it as an opaque string.
 *
 * <p><b>Constant-time compare.</b> {@code expected.equals(given)} stops at the first different character, so the
 * response time leaks how much of a guess was right. Hashing both values to SHA-256 first gives two arrays of the
 * same length (so the length isn't leaked either), and {@link MessageDigest#isEqual} always looks at every byte.
 */
public final class HookSecret {

    private final byte[] expectedHash;

    public HookSecret(String expected) {
        this.expectedHash = expected == null || expected.isBlank() ? null : sha256(expected);
    }

    /** No secret configured = nothing matches (fail closed), so a forgotten HOOK_SECRET never means "open". */
    public boolean isConfigured() {
        return expectedHash != null;
    }

    public boolean matches(String given) {
        if (expectedHash == null || given == null) return false;
        return MessageDigest.isEqual(expectedHash, sha256(given));
    }

    static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
