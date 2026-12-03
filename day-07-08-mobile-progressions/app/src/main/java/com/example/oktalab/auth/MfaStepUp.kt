package com.example.oktalab.auth

/**
 * Step 27 (Lab 8.2): MFA step-up inside the app.
 *
 * After the password, Okta answers 403 mfa_required with an mfa_token. That token is the ONLY link between the
 * password you just proved and the second factor you are about to prove, so the app:
 *  - keeps it in memory only (never stored, never shown, redacted toString),
 *  - knows it expires (about 5 minutes) and asks for the password again instead of sending a dead token,
 *  - checks the code's format locally, so a typo costs no request (and no failed attempt in the System Log),
 *  - forgets it after tokens arrive, after a hard failure, and on sign-out.
 */
class PendingMfa(private val mfaToken: String, val receivedAtEpochSeconds: Long, private val lifetimeSeconds: Long = LIFETIME_SECONDS) {
    fun secondsLeft(nowEpochSeconds: Long): Long = (receivedAtEpochSeconds + lifetimeSeconds - nowEpochSeconds).coerceAtLeast(0)
    fun isExpired(nowEpochSeconds: Long): Boolean = secondsLeft(nowEpochSeconds) == 0L

    /** The token, only while it is still usable. */
    fun tokenOrNull(nowEpochSeconds: Long): String? = if (isExpired(nowEpochSeconds)) null else mfaToken

    override fun toString() = "PendingMfa(mfaToken=***, receivedAt=$receivedAtEpochSeconds)"

    companion object {
        /** Okta documents the mfa_token as short-lived; 5 minutes is what the lab org shows. */
        const val LIFETIME_SECONDS = 300L

        /** A TOTP from Google Authenticator / Okta Verify is 6 digits. Returns a message, or null when it looks right. */
        fun checkOtp(code: String): String? = when {
            code.isBlank() -> "Type the 6-digit code from your authenticator app."
            !code.all(Char::isDigit) -> "The code is digits only."
            code.length != 6 -> "The code has 6 digits (you typed ${code.length})."
            else -> null
        }

        /** What the screen says right after mfa_required. */
        fun prompt(secondsLeft: Long): String =
            "Password OK. Okta wants a second factor (mfa_required).\n" +
                "Type the 6-digit code from Google Authenticator (or Okta Verify) and tap Direct Auth: verify code,\n" +
                "or tap Direct Auth: Okta Verify push if this user has Okta Verify.\n" +
                "This step expires in about ${secondsLeft / 60} min ${secondsLeft % 60} s; after that, enter the password again."
    }
}
