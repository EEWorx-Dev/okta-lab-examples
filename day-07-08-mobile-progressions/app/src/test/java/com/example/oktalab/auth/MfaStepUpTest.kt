package com.example.oktalab.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MfaStepUpTest {
    @Test fun `the mfa_token is usable for five minutes, then gone`() {
        val p = PendingMfa("MFA-T", receivedAtEpochSeconds = 1_000)
        assertEquals("MFA-T", p.tokenOrNull(1_000))
        assertEquals(1L, p.secondsLeft(1_299))
        assertTrue(p.isExpired(1_300))
        assertNull(p.tokenOrNull(1_300))
    }

    @Test fun `the mfa_token never shows up in logs`() {
        assertFalse(PendingMfa("MFA-T", 0).toString().contains("MFA-T"))
    }

    @Test fun `code format is checked before any request`() {
        assertTrue(PendingMfa.checkOtp("")!!.contains("6-digit"))
        assertTrue(PendingMfa.checkOtp("12a456")!!.contains("digits only"))
        assertTrue(PendingMfa.checkOtp("12345")!!.contains("you typed 5"))
        assertNull(PendingMfa.checkOtp("123456"))
    }

    @Test fun `the prompt tells the user what to do and how long it lasts`() {
        val text = PendingMfa.prompt(299)
        assertTrue(text.contains("mfa_required"))
        assertTrue(text.contains("4 min 59 s"))
    }
}
