package com.example.oktalab.auth

import com.example.oktalab.auth.TokenKeeper.Snapshot
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TokenKeeperTest {
    private var now = 1_000L
    private var snapshot: Snapshot? = Snapshot("AT1", expiresAtEpochSeconds = 1_300, hasRefreshToken = true)
    private val signInReasons = mutableListOf<String>()
    private var nextOutcome: RefreshOutcome = RefreshOutcome.Refreshed(rotated = true, expiresIn = 300)
    private var networkRefreshes = 0

    private fun keeper(refreshDelayMs: Long = 0) = TokenKeeper(
        current = { snapshot },
        doRefresh = {
            networkRefreshes++
            delay(refreshDelayMs)
            if (nextOutcome is RefreshOutcome.Refreshed) snapshot = Snapshot("AT${networkRefreshes + 1}", now + 300, true)
            nextOutcome
        },
        onSignInRequired = { signInReasons += it; snapshot = null },
        nowEpochSeconds = { now },
    )

    @Test fun `a fresh token is used as is`() = runBlocking {
        val k = keeper()
        assertEquals("AT1", k.accessToken())
        assertEquals(0, networkRefreshes)
    }

    @Test fun `refreshes before expiry, inside the skew window`() = runBlocking {
        now = 1_250 // 50 s left, skew is 60 s
        val k = keeper()
        assertEquals("AT2", k.accessToken())
        assertEquals(1, networkRefreshes)
    }

    @Test fun `concurrent callers share ONE refresh (no accidental refresh-token reuse)`() = runBlocking {
        now = 1_299
        val k = keeper(refreshDelayMs = 50)
        val tokens = (1..10).map { async { k.accessToken() } }.awaitAll()
        assertEquals(1, networkRefreshes)
        assertEquals(1, k.refreshCount)
        assertTrue(tokens.all { it == "AT2" })
    }

    @Test fun `401 refreshes once and retries once, never loops`() = runBlocking {
        val k = keeper()
        var calls = 0
        val result = k.callWithRetry({ it == 401 }) { calls++; 401 }
        assertEquals(401, result)
        assertEquals(2, calls)
        assertEquals(1, networkRefreshes)

        calls = 0
        val ok = k.callWithRetry({ it == 401 }) { calls++; if (calls == 1) 401 else 200 }
        assertEquals(200, ok)
    }

    @Test fun `invalid_grant clears the credential and asks for sign-in`() = runBlocking {
        now = 1_299
        nextOutcome = TokenKeeper.classify(400, "invalid_grant", "The refresh token is invalid or expired.")
        val k = keeper()
        assertNull(k.accessToken())
        assertEquals(1, signInReasons.size)
        assertTrue(signInReasons[0].startsWith("invalid_grant"))
        assertNull(k.accessToken()) // nothing stored any more
    }

    @Test fun `expired without a refresh token goes straight to sign-in`() = runBlocking {
        snapshot = Snapshot("AT1", 900, hasRefreshToken = false)
        assertNull(keeper().accessToken())
        assertEquals(0, networkRefreshes)
        assertTrue(signInReasons.single().contains("offline_access"))
    }

    @Test fun `classify maps OAuth errors`() {
        assertTrue(TokenKeeper.classify(400, "invalid_grant", null) is RefreshOutcome.SignInRequired)
        assertTrue(TokenKeeper.classify(401, "invalid_client", null) is RefreshOutcome.SignInRequired)
        assertTrue(TokenKeeper.classify(429, null, null) is RefreshOutcome.Failed)
        assertEquals(RefreshOutcome.Failed("refresh failed (HTTP 500)"), TokenKeeper.classify(500, null, null))
    }

    @Test fun `fingerprints show rotation without revealing the token`() {
        val a = TokenKeeper.fingerprint("refresh-token-one")!!
        assertEquals(8, a.length)
        assertNotEquals(a, TokenKeeper.fingerprint("refresh-token-two"))
        assertEquals(a, TokenKeeper.fingerprint("refresh-token-one"))
        assertNull(TokenKeeper.fingerprint(null))
    }
}
