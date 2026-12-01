package com.example.oktalab.auth

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Step 23 (Lab 8.1, classroom demo only): send an OLD refresh token to /token again, as an attacker
 * with a copied token would. With rotation on and grace period 0, Okta answers invalid_grant, logs
 * app.oauth2.as.token.detect_reuse, and revokes the token family, so the app's next normal refresh
 * fails as well. The old token is held in memory only and is never shown.
 */
class RefreshTokenReplay(private val http: OkHttpClient = OkHttpClient()) {

    data class Result(val httpStatus: Int, val error: String?, val description: String?) {
        val rejected: Boolean get() = httpStatus == 400 && error == "invalid_grant"
        fun describe(): String = if (rejected)
            "Okta rejected the reused refresh token (invalid_grant). Check the System Log for app.oauth2.as.token.detect_reuse; " +
                "the app's current refresh token is now revoked too."
        else if (httpStatus in 200..299) "Okta ACCEPTED the old refresh token: rotation is off, or the grace period hasn't passed."
        else "HTTP $httpStatus ${error ?: ""} ${description ?: ""}".trim()
    }

    suspend fun replay(tokenEndpoint: String, clientId: String, oldRefreshToken: String, scope: String): Result {
        val body = FormBody.Builder()
            .add("client_id", clientId)
            .add("grant_type", "refresh_token")
            .add("refresh_token", oldRefreshToken)
            .add("scope", scope)
            .build()
        val request = Request.Builder().url(tokenEndpoint).post(body).header("Accept", "application/json").build()
        return withContext(Dispatchers.IO) {
            http.newCall(request).execute().use { response ->
                val json = runCatching { Json.parseToJsonElement(response.body.string()) as JsonObject }.getOrNull()
                fun field(name: String) = (json?.get(name) as? JsonPrimitive)?.content
                // Never return or log token fields from a 200 response; only the status matters here.
                Result(response.code, field("error"), field("error_description"))
            }
        }
    }

    companion object {
        /** Okta custom authorization server: {issuer}/v1/token. */
        fun tokenEndpointFor(issuer: String) = issuer.trimEnd('/') + "/v1/token"
    }
}
