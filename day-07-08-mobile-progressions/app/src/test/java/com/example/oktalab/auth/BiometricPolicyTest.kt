package com.example.oktalab.auth

import com.example.oktalab.auth.BiometricPolicy.Readiness
import com.example.oktalab.auth.BiometricPolicy.UnlockFailure
import java.security.GeneralSecurityException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BiometricPolicyTest {
    // Same simple names the SDK / Android use; classify() matches on the name so it runs on the JVM.
    private class TokenEncryptionKeyInvalidatedException : Exception("key invalidated")
    private class KeyPermanentlyInvalidatedException : GeneralSecurityException("keystore")

    @Test fun `readiness maps the BiometricManager codes`() {
        assertEquals(Readiness.READY, BiometricPolicy.readiness(0))
        assertEquals(Readiness.NONE_ENROLLED, BiometricPolicy.readiness(11))
        assertEquals(Readiness.NO_HARDWARE, BiometricPolicy.readiness(12))
        assertEquals(Readiness.NO_HARDWARE, BiometricPolicy.readiness(-2))
        assertEquals(Readiness.TEMPORARILY_UNAVAILABLE, BiometricPolicy.readiness(1))
        assertEquals(Readiness.UPDATE_REQUIRED, BiometricPolicy.readiness(15))
        assertEquals(Readiness.UNKNOWN, BiometricPolicy.readiness(-1))
    }

    @Test fun `cancel and negative button keep the tokens`() {
        assertEquals(UnlockFailure.Cancelled, BiometricPolicy.classify(GeneralSecurityException("x"), 10))
        assertEquals(UnlockFailure.Cancelled, BiometricPolicy.classify(GeneralSecurityException("x"), 13))
        assertEquals(UnlockFailure.Cancelled, BiometricPolicy.classify(GeneralSecurityException("x"), 5))
    }

    @Test fun `lockouts are told apart`() {
        assertEquals(UnlockFailure.Locked(false), BiometricPolicy.classify(GeneralSecurityException("x"), 7))
        assertEquals(UnlockFailure.Locked(true), BiometricPolicy.classify(GeneralSecurityException("x"), 9))
    }

    @Test fun `an invalidated key anywhere in the cause chain means reset and sign in again`() {
        assertEquals(UnlockFailure.KeyInvalidated, BiometricPolicy.classify(TokenEncryptionKeyInvalidatedException()))
        assertEquals(UnlockFailure.KeyInvalidated, BiometricPolicy.classify(RuntimeException("wrap", KeyPermanentlyInvalidatedException())))
        assertTrue(UnlockFailure.KeyInvalidated.advice.contains("sign in again"))
    }

    @Test fun `anything else is reported with its message`() {
        assertEquals(UnlockFailure.Other("boom"), BiometricPolicy.classify(IllegalStateException("boom")))
    }

    @Test fun `timeout description`() {
        assertTrue(BiometricPolicy.describeTimeout(0).startsWith("auth-per-use"))
        assertTrue(BiometricPolicy.describeTimeout(5).contains("5 s"))
    }
}
