package com.example.oktalab.auth

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Step 24 (Lab 8.2): native MFA with Okta Direct Authentication: your own screens, no browser.
 * Step 26: the same calls against the ORDERS authorization server ({issuer}/v1/...), so the tokens are
 * for aud=api://orders, exactly like the browser sign-in of Step 19. The calls (relative to baseUrl):
 *
 *   1. POST /v1/token  grant_type=password            -> 403 mfa_required + mfa_token  (or tokens, password-only policy)
 *   2a. POST /v1/challenge  mfa_token, challenge_types_supported=...mfa-oob, channel_hint=push -> oob_code, interval
 *       POST /v1/token  grant_type=http://auth0.com/oauth/grant-type/mfa-oob (poll) -> authorization_pending ... tokens
 *   2b. POST /v1/token  grant_type=http://auth0.com/oauth/grant-type/mfa-otp, otp=123456 -> tokens or invalid_grant
 *
 * Public client: client_id only, no secret. The SDK module com.okta.kotlin:okta-direct-auth (1.1.0 in BOM 3.2.0)
 * wraps the same protocol; this hand-written client keeps every request visible for the lab.
 */
class DirectAuthClient(
    baseUrl: String, // Step 26: the issuer, https://{yourOktaDomain}/oauth2/{ordersAuthServerId}
    private val clientId: String,
    private val http: OkHttpClient = OkHttpClient(),
    private val sleep: suspend (Long) -> Unit = { delay(it) },
) {
    private val tokenUrl = baseUrl.trimEnd('/') + "/v1/token"
    private val challengeUrl = baseUrl.trimEnd('/') + "/v1/challenge"

    /** Step 1: username + password. Step 26: [scope] is the app's own scopes (see [scopeFor]). */
    suspend fun password(username: String, password: String, scope: String = "openid profile"): DirectAuthStep =
        post(tokenUrl, "grant_type" to "password", "username" to username, "password" to password, "scope" to scope)

    /** Step 2a: ask Okta to push to Okta Verify. */
    suspend fun challengePush(mfaToken: String): DirectAuthStep =
        post(challengeUrl, "mfa_token" to mfaToken, "challenge_types_supported" to MFA_OOB, "channel_hint" to "push")

    /** One poll of the push result. Step 27: [scope] again, so offline_access gives a refresh token. */
    suspend fun pollOob(mfaToken: String, oobCode: String, scope: String = "openid profile"): DirectAuthStep =
        post(tokenUrl, "grant_type" to MFA_OOB, "mfa_token" to mfaToken, "oob_code" to oobCode, "scope" to scope)

    /** Polls every [DirectAuthStep.Challenge.interval] seconds until tokens, a denial, or the challenge expires. */
    suspend fun waitForPush(
        mfaToken: String,
        challenge: DirectAuthStep.Challenge,
        scope: String = "openid profile",
        onPending: (Int) -> Unit = {},
    ): DirectAuthStep {
        var interval = challenge.interval.coerceAtLeast(1)
        var waited = 0
        var attempt = 0
        while (waited < challenge.expiresIn) {
            sleep(interval * 1000L)
            waited += interval
            when (val step = pollOob(mfaToken, challenge.oobCode, scope)) {
                DirectAuthStep.Pending -> onPending(++attempt)
                DirectAuthStep.SlowDown -> interval += 5 // RFC 8628: back off by 5 s
                else -> return step
            }
        }
        return DirectAuthStep.Failed("expired_token", "No answer to the push before the challenge expired.")
    }

    /** Step 2b: a code from Okta Verify (or another OTP authenticator). Step 27: pass the app scopes as [scope]. */
    suspend fun otp(mfaToken: String, otp: String, scope: String = "openid profile"): DirectAuthStep =
        post(tokenUrl, "grant_type" to MFA_OTP, "mfa_token" to mfaToken, "otp" to otp, "scope" to scope)

    private suspend fun post(url: String, vararg fields: Pair<String, String>): DirectAuthStep {
        val form = FormBody.Builder().add("client_id", clientId)
        fields.forEach { (k, v) -> form.add(k, v) }
        val request = Request.Builder().url(url).post(form.build()).header("Accept", "application/json").build()
        return withContext(Dispatchers.IO) {
            runCatching {
                http.newCall(request).execute().use { r -> interpret(r.code, r.body.string()) }
            }.getOrElse { DirectAuthStep.Failed("network_error", it.message) }
        }
    }

    companion object {
        /**
         * Step 26: the scopes to ask for, from the same `scopes` line as the browser sign-in.
         * device_sso is dropped: Native SSO (Step 22) belongs to the browser-signed-in app, and the
         * Direct Auth rule on the Orders server does not allow it.
         */
        fun scopeFor(configScopes: List<String>): String = configScopes.filter { it != "device_sso" }.joinToString(" ")

        /** Step 26: checked before any request, so an empty form never reaches Okta (or the System Log). */
        fun checkInput(clientId: String, username: String, password: String): String? = when {
            clientId.isBlank() || clientId.contains("{") -> "Set directAuthClientId in local.properties (the Lab Direct Auth app's Client ID)."
            username.isBlank() -> "Enter your Okta username."
            password.isEmpty() -> "Enter your password."
            else -> null
        }

        const val MFA_OOB = "http://auth0.com/oauth/grant-type/mfa-oob"
        const val MFA_OTP = "http://auth0.com/oauth/grant-type/mfa-otp"

        /** Turns one HTTP answer into the next step of the flow (pure; unit-tested). */
        fun interpret(status: Int, body: String): DirectAuthStep {
            val json = runCatching { Json.parseToJsonElement(body) as JsonObject }.getOrNull()
                ?: return DirectAuthStep.Failed("invalid_response", "HTTP $status, not JSON")
            fun s(name: String) = (json[name] as? JsonPrimitive)?.content
            fun i(name: String) = (json[name] as? JsonPrimitive)?.intOrNull
            // Step 29: an unknown client_id comes back in Okta's API error shape (errorCode/errorSummary), not OAuth's.
            val error = s("error") ?: s("errorCode")?.takeIf { it == "invalid_client" }
            if (error == "invalid_client" && s("error") == null) return DirectAuthStep.Failed(error, s("errorSummary"))
            return when {
                status == 200 && s("access_token") != null -> DirectAuthStep.Tokens(
                    TokenSet(s("access_token")!!, s("id_token"), s("refresh_token"), i("expires_in") ?: 0, s("scope"))
                )
                status == 200 && s("oob_code") != null -> DirectAuthStep.Challenge(
                    oobCode = s("oob_code")!!, interval = i("interval") ?: 5, expiresIn = i("expires_in") ?: 300,
                    bindingMethod = s("binding_method"), bindingCode = s("binding_code"),
                )
                error == "mfa_required" && s("mfa_token") != null -> DirectAuthStep.MfaRequired(s("mfa_token")!!)
                error == "authorization_pending" -> DirectAuthStep.Pending
                error == "slow_down" -> DirectAuthStep.SlowDown
                else -> DirectAuthStep.Failed(error ?: "http_$status", s("error_description"))
            }
        }
    }
}

/** Tokens from Direct Authentication. toString() is redacted so they can't leak into logs by accident. */
class TokenSet(val accessToken: String, val idToken: String?, val refreshToken: String?, val expiresIn: Int, val scope: String?) {
    override fun toString() = "TokenSet(expiresIn=$expiresIn, scope=$scope, idToken=${idToken != null}, refreshToken=${refreshToken != null})"
}

sealed interface DirectAuthStep {
    data class Tokens(val tokens: TokenSet) : DirectAuthStep
    /** The mfa_token is short-lived (about 5 minutes) and only good for finishing THIS sign-in. */
    data class MfaRequired(val mfaToken: String) : DirectAuthStep {
        override fun toString() = "MfaRequired(mfaToken=***)"
    }
    data class Challenge(val oobCode: String, val interval: Int, val expiresIn: Int, val bindingMethod: String?, val bindingCode: String?) : DirectAuthStep
    data object Pending : DirectAuthStep
    data object SlowDown : DirectAuthStep
    data class Failed(val error: String, val description: String?) : DirectAuthStep

    fun describe(): String = when (this) {
        is Tokens -> "Signed in with Direct Authentication: $tokens"
        is MfaRequired -> "Password OK, MFA required (mfa_token received). Choose Push or OTP."
        is Challenge -> "Push sent to Okta Verify." + (bindingCode?.let { " Number challenge: pick $it on your phone." } ?: "") +
            " Polling every $interval s."
        Pending -> "Waiting for approval (authorization_pending)..."
        SlowDown -> "Okta asked us to slow down."
        is Failed -> "Failed: $error" + (description?.let { ": $it" } ?: "") + hint()
    }

    private fun hint(): String = if (this is Failed && error == "invalid_grant" && description?.contains("sign on policy") == true)
        "\n(No enrolled second factor for this user, or the app's sign-in policy doesn't allow it.)" else ""
}
