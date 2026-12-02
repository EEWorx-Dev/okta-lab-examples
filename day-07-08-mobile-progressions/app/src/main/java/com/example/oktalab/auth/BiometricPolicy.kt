package com.example.oktalab.auth

/**
 * Step 21: decisions around the biometric-gated token key, as plain Kotlin so they are unit-tested.
 *
 * The Android side (MainActivity) turns BiometricManager.canAuthenticate(...) and the exceptions thrown
 * while reading the stored credential into the inputs below; this object decides what the app does.
 * Codes are the androidx.biometric constants (BiometricManager / BiometricPrompt).
 */
object BiometricPolicy {
    // BiometricManager.canAuthenticate(...) results
    const val BIOMETRIC_SUCCESS = 0
    const val BIOMETRIC_STATUS_UNKNOWN = -1
    const val BIOMETRIC_ERROR_UNSUPPORTED = -2
    const val BIOMETRIC_ERROR_HW_UNAVAILABLE = 1
    const val BIOMETRIC_ERROR_NONE_ENROLLED = 11
    const val BIOMETRIC_ERROR_NO_HARDWARE = 12
    const val BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED = 15

    // BiometricPrompt error codes
    const val ERROR_CANCELED = 5
    const val ERROR_LOCKOUT = 7
    const val ERROR_LOCKOUT_PERMANENT = 9
    const val ERROR_USER_CANCELED = 10
    const val ERROR_NEGATIVE_BUTTON = 13

    enum class Readiness(val message: String) {
        READY("Biometric unlock is available."),
        NONE_ENROLLED("No fingerprint or face enrolled: set a screen lock and enroll one, or keep requireBiometric=false."),
        NO_HARDWARE("This device has no biometric hardware: keep requireBiometric=false (or use device credential)."),
        TEMPORARILY_UNAVAILABLE("Biometric hardware is busy or unavailable right now: try again."),
        UPDATE_REQUIRED("A security update is required before biometrics can be used."),
        UNKNOWN("Biometric status unknown on this OS version."),
    }

    /** Lab 7.3 stretch: check BEFORE storing tokens, because the SDK doesn't. */
    fun readiness(canAuthenticate: Int): Readiness = when (canAuthenticate) {
        BIOMETRIC_SUCCESS -> Readiness.READY
        BIOMETRIC_ERROR_NONE_ENROLLED -> Readiness.NONE_ENROLLED
        BIOMETRIC_ERROR_NO_HARDWARE, BIOMETRIC_ERROR_UNSUPPORTED -> Readiness.NO_HARDWARE
        BIOMETRIC_ERROR_HW_UNAVAILABLE -> Readiness.TEMPORARILY_UNAVAILABLE
        BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED -> Readiness.UPDATE_REQUIRED
        else -> Readiness.UNKNOWN
    }

    /** What went wrong while unlocking the stored credential. */
    sealed interface UnlockFailure {
        val advice: String

        /** The user pressed Cancel or dismissed the prompt: keep the tokens, offer to try again. */
        data object Cancelled : UnlockFailure {
            override val advice = "Unlock cancelled. Tokens are still stored; tap Unlock to try again."
        }

        /** Too many failed attempts: wait (or unlock the device with the PIN) and try again. */
        data class Locked(val permanent: Boolean) : UnlockFailure {
            override val advice = if (permanent) "Biometrics locked: unlock the device with its PIN/pattern first."
            else "Too many attempts: wait 30 seconds and try again."
        }

        /**
         * The enrolled biometrics changed, so Android permanently invalidated the key. The encrypted tokens can
         * never be decrypted again: delete them locally and sign in again. (The KMP storage does not auto-delete.)
         */
        data object KeyInvalidated : UnlockFailure {
            override val advice = "Biometrics changed: the stored tokens are unreadable. Reset local tokens, then sign in again."
        }

        data class Other(val message: String) : UnlockFailure {
            override val advice = "Unlock failed: $message"
        }
    }

    private val invalidatedTypes = setOf(
        "TokenEncryptionKeyInvalidatedException", // auth-foundation KMP storage
        "BiometricKeyInvalidatedException",        // auth-foundation, carries the tokenId
        "KeyPermanentlyInvalidatedException",      // android.security.keystore
    )

    /**
     * Classifies a failure from reading the credential. [biometricErrorCode] is the BiometricPrompt error code
     * when the SDK reported one (BiometricAuthenticationException with OnAuthenticationError), else null.
     */
    fun classify(error: Throwable, biometricErrorCode: Int? = null): UnlockFailure {
        if (generateSequence(error) { it.cause }.any { it.javaClass.simpleName in invalidatedTypes }) return UnlockFailure.KeyInvalidated
        return when (biometricErrorCode) {
            ERROR_USER_CANCELED, ERROR_NEGATIVE_BUTTON, ERROR_CANCELED -> UnlockFailure.Cancelled
            ERROR_LOCKOUT -> UnlockFailure.Locked(permanent = false)
            ERROR_LOCKOUT_PERMANENT -> UnlockFailure.Locked(permanent = true)
            else -> UnlockFailure.Other(error.message ?: error.javaClass.simpleName)
        }
    }

    /** Timeout guidance shown on screen: 0 = prompt for every read, n = one prompt opens an n-second window. */
    fun describeTimeout(seconds: Int): String =
        if (seconds <= 0) "auth-per-use: every token read shows the prompt" else "one prompt unlocks token reads for $seconds s"
}
