package com.example.oktalab.auth

import java.security.MessageDigest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Step 23 (Lab 8.1): keep the access token fresh when Okta ROTATES refresh tokens.
 *
 * With "Rotate token after every use" each refresh returns a new refresh token and the old one dies.
 * If an old one is ever presented again (grace period 0), Okta treats it as stolen: it logs
 * app.oauth2.as.token.detect_reuse and revokes the whole token family, so the NEW refresh token fails too.
 *
 * The classic way an honest app triggers that: two API calls notice an expired token at the same moment
 * and both refresh with the same refresh token. So this class:
 *  1. refreshes BEFORE expiry (with [skewSeconds] of margin) instead of waiting for a 401,
 *  2. runs at most ONE refresh at a time; callers that were waiting share its result (single flight),
 *  3. on a 401 refreshes once and retries once, never in a loop,
 *  4. on invalid_grant stops, clears the local credential, and asks the user to sign in again.
 */
class TokenKeeper(
    private val current: suspend () -> Snapshot?,
    private val doRefresh: suspend () -> RefreshOutcome,
    private val onSignInRequired: suspend (reason: String) -> Unit,
    private val nowEpochSeconds: () -> Long = { System.currentTimeMillis() / 1000 },
    private val skewSeconds: Long = 60,
) {
    /** What the keeper needs to know about the stored tokens (no refresh token value). */
    data class Snapshot(val accessToken: String, val expiresAtEpochSeconds: Long?, val hasRefreshToken: Boolean)

    private val mutex = Mutex()
    @Volatile private var generation = 0L
    @Volatile private var last: RefreshOutcome? = null

    /** Pass to [refresh] so callers that started together share one refresh. */
    val generationNow: Long get() = generation

    /** Number of refreshes that really went to Okta (for the screen and the tests). */
    @Volatile var refreshCount = 0
        private set

    /** A non-expired access token, refreshing first if it expires within [skewSeconds]; null = sign in. */
    suspend fun accessToken(): String? {
        val seen = generation
        val snap = current() ?: return null
        val expiresAt = snap.expiresAtEpochSeconds
        val fresh = expiresAt == null || expiresAt - nowEpochSeconds() > skewSeconds
        if (fresh) return snap.accessToken
        if (!snap.hasRefreshToken) {
            onSignInRequired("access token expired and there is no refresh token (offline_access missing?)")
            return null
        }
        return when (refresh(seen)) {
            is RefreshOutcome.Refreshed -> current()?.accessToken
            else -> null
        }
    }

    /** Refresh now (button / 401). Concurrent callers share one network refresh. */
    suspend fun refresh(seenGeneration: Long = generation): RefreshOutcome = mutex.withLock {
        val shared = last
        if (generation != seenGeneration && shared != null) return shared // someone refreshed while we waited
        val outcome = doRefresh()
        refreshCount++
        generation++
        last = outcome
        if (outcome is RefreshOutcome.SignInRequired) onSignInRequired(outcome.reason)
        outcome
    }

    /**
     * Runs an API call; on 401 refreshes once and retries once (Lab 8.1 stretch).
     * [isUnauthorized] tells the keeper whether the result was a 401.
     */
    suspend fun <R> callWithRetry(isUnauthorized: (R) -> Boolean, block: suspend () -> R): R {
        val seen = generation
        val first = block()
        if (!isUnauthorized(first)) return first
        return when (refresh(seen)) {
            is RefreshOutcome.Refreshed -> block()
            else -> first
        }
    }

    companion object {
        /** Maps an OAuth error from /token to what the app should do. */
        fun classify(httpStatus: Int?, oauthError: String?, description: String?): RefreshOutcome = when {
            oauthError == "invalid_grant" -> RefreshOutcome.SignInRequired(
                "invalid_grant: the refresh token is expired, revoked or was reused " +
                    "(rotation + reuse detection revokes the whole family). ${description ?: ""}".trim()
            )
            oauthError == "invalid_client" || oauthError == "unauthorized_client" ->
                RefreshOutcome.SignInRequired("$oauthError: the app is not allowed to refresh (Refresh Token grant off?)")
            httpStatus == 429 -> RefreshOutcome.Failed("rate limited (429): try again in a minute")
            else -> RefreshOutcome.Failed(listOfNotNull(oauthError, description).joinToString(": ").ifEmpty { "refresh failed (HTTP $httpStatus)" })
        }

        /** A short, one-way fingerprint so the screen can show "rotated" without showing a token. */
        fun fingerprint(token: String?): String? = token?.let {
            MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).take(4).joinToString("") { b -> "%02x".format(b) }
        }
    }
}

sealed interface RefreshOutcome {
    /** [rotated] = Okta returned a different refresh token than the one we sent. */
    data class Refreshed(val rotated: Boolean, val expiresIn: Int) : RefreshOutcome
    data class SignInRequired(val reason: String) : RefreshOutcome
    data class Failed(val message: String) : RefreshOutcome
}
