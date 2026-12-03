package com.example.oktalab.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * Step 20: calls the Day 5 orders API (Spring resource server) with the access token as a Bearer token.
 *
 * The API checks signature, iss, aud = api://orders and exp, then scopes and permissions
 * (Day 5 Steps 03-08). This client only attaches the token and explains the answer:
 * 401 = the token itself was rejected, 403 = valid token but not allowed.
 *
 * [accessToken] is asked for a token on every call, so later steps can plug in refresh logic
 * (Step 23) without touching this class.
 */
class OrdersApiClient(
    baseUrl: String,
    private val accessToken: suspend () -> String?,
    private val http: OkHttpClient = OkHttpClient(),
) {
    private val base = baseUrl.trimEnd('/')

    /** The lab API (api.okta-lab.eeworx.dev) serves "who am I" from the Day 5 authz showcase: /api/authz/whoami. */
    suspend fun whoami(): ApiResult = get(WHOAMI_PATH)

    suspend fun listOrders(): ApiResult = get("/api/orders")

    suspend fun get(path: String): ApiResult {
        val token = accessToken() ?: return ApiResult.NoToken
        val request = Request.Builder()
            .url(base + path)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
            .build()
        return withContext(Dispatchers.IO) {
            runCatching { http.newCall(request).execute().use { toResult(it) } }
                .getOrElse { ApiResult.NetworkError(it.message ?: it.javaClass.simpleName) }
        }
    }

    private fun toResult(response: Response): ApiResult {
        val body = response.body.string()
        return when (response.code) {
            in 200..299 -> ApiResult.Ok(response.code, pretty(body))
            401 -> ApiResult.Unauthorized(BearerChallenge.parse(response.header("WWW-Authenticate")))
            403 -> ApiResult.Forbidden(BearerChallenge.parse(response.header("WWW-Authenticate")), body.take(300))
            else -> ApiResult.HttpError(response.code, body.take(300))
        }
    }

    private fun pretty(body: String): String = runCatching {
        prettyJson.encodeToString(JsonElement.serializer(), Json.parseToJsonElement(body))
    }.getOrDefault(body)

    companion object {
        const val WHOAMI_PATH = "/api/authz/whoami"
        private val prettyJson = Json { prettyPrint = true }
    }
}

/** What the screen shows for one API call. Never contains the token. */
sealed interface ApiResult {
    data class Ok(val status: Int, val body: String) : ApiResult
    data class Unauthorized(val challenge: BearerChallenge) : ApiResult
    data class Forbidden(val challenge: BearerChallenge, val body: String) : ApiResult
    data class HttpError(val status: Int, val body: String) : ApiResult
    data class NetworkError(val message: String) : ApiResult
    data object NoToken : ApiResult

    fun describe(): String = when (this) {
        is Ok -> "HTTP $status\n$body"
        is Unauthorized -> "HTTP 401: the API rejected the token (${challenge.error ?: "no error code"}): ${challenge.description ?: ""}"
        is Forbidden -> "HTTP 403: token accepted, access denied (${challenge.error ?: "forbidden"}" +
            (challenge.scope?.let { ", needs scope $it" } ?: "") + ")"
        is HttpError -> "HTTP $status\n$body"
        is NetworkError -> "Network error: $message"
        NoToken -> "No usable access token: sign in (or refresh) first."
    }
}

/** RFC 6750 WWW-Authenticate: Bearer error="invalid_token", error_description="...", scope="...". */
data class BearerChallenge(val error: String?, val description: String?, val scope: String?) {
    companion object {
        private val param = Regex("""(\w+)="([^"]*)"""")

        fun parse(header: String?): BearerChallenge {
            if (header == null || !header.trim().startsWith("Bearer", ignoreCase = true)) return BearerChallenge(null, null, null)
            val values = param.findAll(header).associate { it.groupValues[1] to it.groupValues[2] }
            return BearerChallenge(values["error"], values["error_description"], values["scope"])
        }
    }
}
