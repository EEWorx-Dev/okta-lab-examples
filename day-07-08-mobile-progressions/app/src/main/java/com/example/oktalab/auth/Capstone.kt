package com.example.oktalab.auth

/**
 * Step 25 (Lab 8.3): the capstone in code. Sign in, lock it, keep it fresh, pass MFA, sign out cleanly.
 */

/**
 * A clean sign-out is three different things, in this order:
 *  1. end the Okta browser session (otherwise the next sign-in is silent SSO, no password),
 *  2. revoke the refresh token at Okta (otherwise a copied token keeps working for days),
 *  3. delete the local credential (otherwise the app still "looks" signed in).
 * Steps 1 and 2 may fail (offline, user closed the tab); step 3 must ALWAYS run, then we verify.
 */
class SignOutPlan(
    private val endBrowserSession: (suspend () -> Result<Unit>)?, // null when there is no ID token (or no browser session)
    private val revokeRefreshToken: (suspend () -> Result<Unit>)?, // null when there is no refresh token
    private val deleteLocal: suspend () -> Result<Unit>,
    private val isSignedOut: suspend () -> Boolean,
    // Step 28: Direct Auth never opened a browser, so there is no Okta browser session to end.
    private val browserSkipReason: String = "skipped: no ID token",
) {
    data class StepResult(val name: String, val ok: Boolean, val detail: String)

    suspend fun run(): List<StepResult> {
        val results = mutableListOf<StepResult>()
        suspend fun step(name: String, action: (suspend () -> Result<Unit>)?, skipped: String) {
            if (action == null) { results += StepResult(name, true, skipped); return }
            val r = runCatching { action() }.getOrElse { Result.failure(it) }
            results += StepResult(name, r.isSuccess, r.exceptionOrNull()?.message ?: "done")
        }
        step("End Okta browser session", endBrowserSession, browserSkipReason)
        step("Revoke refresh token", revokeRefreshToken, "skipped: no refresh token")
        step("Delete local credential", deleteLocal, "")
        val clean = runCatching { isSignedOut() }.getOrDefault(false)
        results += StepResult("Verify: no stored credential", clean, if (clean) "next launch shows Signed out" else "a credential is still stored!")
        return results
    }

    companion object {
        fun describe(results: List<StepResult>): String =
            results.joinToString("\n") { (if (it.ok) "[ok]   " else "[FAIL] ") + it.name + (if (it.detail.isNotEmpty()) ": ${it.detail}" else "") } +
                "\n" + if (results.all { it.ok }) "Signed out cleanly." else "Sign-out incomplete: see the failed step."
    }
}

/** What the trainer looks for in the capstone demo, computed from what the app has seen. */
data class CapstoneState(
    val signedIn: Boolean,
    val biometricGate: Boolean,
    val sawRotation: Boolean,
    val amr: List<String>,
    val ordersApiOk: Boolean,
    val cleanSignOut: Boolean,
    val embedded: Boolean = false, // Step 28: signed in with Direct Auth (no browser)
) {
    val mfaPassed: Boolean get() = "mfa" in amr

    fun checklist(): List<Pair<String, Boolean>> = listOf(
        (if (embedded) "1. Sign in: in the app with Direct Authentication, no browser (Day 8)"
        else "1. Sign in: PKCE redirect to com.example.oktalab:/login (Lab 7.2)") to signedIn,
        "2. Lock it: requireBiometric=true (Lab 7.3)" to biometricGate,
        "3. Keep it fresh: a refresh rotated the refresh token (Lab 8.1)" to sawRotation,
        "4. Pass MFA: ID token amr contains mfa (${amr.joinToString(" ").ifEmpty { "no amr yet" }})" to mfaPassed,
        "5. Use it: orders-api answered 200 with the access token (Day 5)" to ordersApiOk,
        "6. Sign out cleanly: ${if (embedded) "" else "browser session, "}refresh token, local copy (Lab 8.3)" to cleanSignOut,
    )

    fun describe(): String = checklist().joinToString("\n") { (item, done) -> (if (done) "[x] " else "[ ] ") + item }
}
