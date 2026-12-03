package com.example.oktalab.auth

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CapstoneTest {
    private val calls = mutableListOf<String>()
    private var stored = true

    private fun plan(browser: Result<Unit>? = Result.success(Unit), revoke: Result<Unit>? = Result.success(Unit)) = SignOutPlan(
        endBrowserSession = browser?.let { r -> { calls += "browser"; r } },
        revokeRefreshToken = revoke?.let { r -> { calls += "revoke"; r } },
        deleteLocal = { calls += "delete"; stored = false; Result.success(Unit) },
        isSignedOut = { !stored },
    )

    @Test fun `steps run in order and the result is verified`() = runBlocking {
        val results = plan().run()
        assertEquals(listOf("browser", "revoke", "delete"), calls)
        assertTrue(results.all { it.ok })
        assertTrue(SignOutPlan.describe(results).endsWith("Signed out cleanly."))
    }

    @Test fun `local delete still runs when Okta calls fail`() = runBlocking {
        val results = plan(browser = Result.failure(IllegalStateException("tab closed")), revoke = Result.failure(RuntimeException("offline"))).run()
        assertEquals(listOf("browser", "revoke", "delete"), calls)
        assertFalse(results[0].ok)
        assertFalse(results[1].ok)
        assertTrue(results[3].ok) // verified signed out locally
        assertTrue(SignOutPlan.describe(results).contains("[FAIL] End Okta browser session: tab closed"))
        assertTrue(SignOutPlan.describe(results).endsWith("Sign-out incomplete: see the failed step."))
    }

    @Test fun `missing ID token or refresh token are skipped, not failed`() = runBlocking {
        val results = plan(browser = null, revoke = null).run()
        assertEquals(listOf("delete"), calls)
        assertTrue(results.all { it.ok })
        assertEquals("skipped: no ID token", results[0].detail)
    }

    @Test fun `a thrown exception counts as a failed step`() = runBlocking {
        val p = SignOutPlan({ throw IllegalStateException("boom") }, null, { stored = false; Result.success(Unit) }, { !stored })
        assertEquals("boom", p.run()[0].detail)
    }

    @Test fun `verification fails if a credential survives`() = runBlocking {
        val p = SignOutPlan(null, null, { Result.success(Unit) }, { false })
        assertFalse(p.run().last().ok)
    }

    @Test fun `capstone checklist`() {
        val s = CapstoneState(signedIn = true, biometricGate = true, sawRotation = true, amr = listOf("pwd", "mfa", "okv"), ordersApiOk = true, cleanSignOut = false)
        assertTrue(s.mfaPassed)
        assertEquals(5, s.checklist().count { it.second })
        assertTrue(s.describe().contains("[ ] 6. Sign out cleanly"))
        assertFalse(s.copy(amr = listOf("pwd")).mfaPassed)
    }

    // Step 28: a Direct Auth sign-in has no browser session to end, and the checklist says so.
    @Test fun `embedded sign-in skips the browser step and says no browser`() = runBlocking {
        val results = SignOutPlan(null, { Result.success(Unit) }, { Result.success(Unit) }, { true },
            browserSkipReason = "skipped: signed in without a browser (Direct Auth)").run()
        assertTrue(results.all { it.ok })
        assertTrue(results[0].detail.contains("without a browser"))
        val s = CapstoneState(signedIn = true, biometricGate = false, sawRotation = true, amr = listOf("google_otp", "mfa", "pwd"),
            ordersApiOk = true, cleanSignOut = true, embedded = true)
        assertTrue(s.describe().contains("no browser"))
        assertTrue(s.mfaPassed)
    }
}
