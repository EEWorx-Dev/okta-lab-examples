package com.example.oktalab.auth

/**
 * Step 29: what each Direct Authentication answer means for the user, what to fix, and where to look.
 *
 * With the browser (Day 7), Okta's own page explained a wrong password, a locked account or a policy denial.
 * With your own screen, YOUR app must. Every mapping below was seen against the lab org (System Log reasons quoted).
 */
object DirectAuthErrors {
    enum class Stage { PASSWORD, OTP, PUSH }

    /**
     * [message]: for the user. [fix]: for the developer/trainer. [systemLog]: what to search for.
     * [restart]: the mfa_token is dead, so the user must start again with the password.
     */
    data class Explanation(val message: String, val fix: String, val systemLog: String, val restart: Boolean) {
        fun describe() = "$message\nWhy / fix: $fix\nSystem Log: $systemLog"
    }

    fun explain(stage: Stage, error: String, description: String?): Explanation {
        val d = description.orEmpty()
        return when {
            // 400 invalid_grant on the password: wrong username/password (or a locked/suspended user).
            error == "invalid_grant" && stage == Stage.PASSWORD && d.contains("sign on policy", ignoreCase = true) -> Explanation(
                "Your account can't sign in to this app with these factors.",
                "The app sign-in policy needs a factor this user hasn't enrolled (Direct Auth cannot enroll one).",
                "app.oauth2.as.token.grant FAILURE", restart = true)
            error == "invalid_grant" && stage == Stage.PASSWORD -> Explanation(
                "Wrong username or password.",
                "invalid_grant \"The credentials provided were invalid.\" Also what a locked-out user sees: check the user in the Admin Console.",
                "app.oauth2.as.token.grant FAILURE invalid_password_credentials", restart = true)
            // 400 invalid_grant on the code: wrong, or already used in this 30 s window. The mfa_token is still good.
            error == "invalid_grant" && stage == Stage.OTP -> Explanation(
                "That code didn't work. Wait for the next code in your authenticator app and try again.",
                "invalid_grant \"The 'otp' provided is either empty or incorrect\": wrong code, a code already used, or the phone clock is off.",
                "app.oauth2.as.token.grant FAILURE direct_auth_invalid_otp", restart = false)
            error == "invalid_grant" -> Explanation(
                "The push was not accepted.", description ?: "invalid_grant", "app.oauth2.as.token.grant FAILURE", restart = true)
            // 403 access_denied: three different situations, told apart by the description.
            error == "access_denied" && d.contains("mfa_token", ignoreCase = true) -> Explanation(
                "This sign-in took too long or was already used. Enter your password again.",
                "The mfa_token expired (about 5 minutes) or was already used for tokens. It is single-use.",
                "app.oauth2.as.token.grant FAILURE direct_auth_expired_token", restart = true)
            error == "access_denied" && d.contains("authenticator cannot be used", ignoreCase = true) -> Explanation(
                "This account has no Okta Verify for push. Use the 6-digit code instead.",
                "The user isn't enrolled in the authenticator for this challenge (push needs Okta Verify).",
                "app.oauth2.as.token.grant FAILURE", restart = false)
            error == "access_denied" && d.contains("policy", ignoreCase = true) -> Explanation(
                "You are signed in, but this app isn't allowed to get these permissions.",
                "\"Policy evaluation failed\": the authorization server's access policy has no rule for this client + grant + scopes " +
                    "(Security > API > Orders > Access Policies > Direct Auth - read only). Asking for a scope the rule doesn't list does this.",
                "app.oauth2.as.token.grant FAILURE no_matching_policy (after user.authentication.auth_via_mfa SUCCESS)", restart = true)
            error == "access_denied" && stage == Stage.PUSH -> Explanation(
                "The push was denied on the phone.", "The user tapped No (or the number didn't match).",
                "user.authentication.auth_via_mfa FAILURE", restart = true)
            error == "access_denied" -> Explanation("Access denied.", description ?: "access_denied", "app.oauth2.as.token.grant FAILURE", restart = true)
            // Push polling states (RFC 8628 style).
            error == "authorization_pending" -> Explanation(
                "Waiting for you to approve the push on your phone...", "Normal while polling; keep the interval.", "-", restart = false)
            error == "slow_down" -> Explanation(
                "Still waiting (Okta asked the app to poll more slowly).", "Add 5 s to the interval.", "-", restart = false)
            error == "expired_token" -> Explanation(
                "The push expired before it was approved. Enter your password again.", "The oob_code lifetime ran out.",
                "app.oauth2.as.token.grant FAILURE", restart = true)
            // Setup mistakes: the app or the server is not configured for Direct Auth.
            error == "unauthorized_client" -> Explanation(
                "This app isn't set up for in-app sign-in.",
                "The app lacks the grant type (Applications > Lab Direct Auth > General > Grant type > Advanced: Resource Owner Password, MFA OTP, MFA OOB). " +
                    "Or directAuthClientId is the browser app's ID.",
                "app.oauth2.as.token.grant FAILURE unauthorized_client", restart = true)
            error == "invalid_client" -> Explanation(
                "This app isn't set up for in-app sign-in.", "directAuthClientId is wrong (no such client in this org).", "-", restart = true)
            error == "unsupported_grant_type" -> Explanation(
                "This app isn't set up for in-app sign-in.", "The authorization server doesn't accept this grant (typo in grant_type?).", "-", restart = true)
            error == "invalid_scope" -> Explanation(
                "This app asked for permissions that don't exist.", "A scope in `scopes` isn't defined on the authorization server.", "-", restart = true)
            error == "network_error" -> Explanation(
                "No connection to Okta. Check the network and try again.", description ?: "network error", "-", restart = false)
            else -> Explanation("Sign-in failed: $error", description ?: "", "app.oauth2.as.token.grant", restart = true)
        }
    }
}
