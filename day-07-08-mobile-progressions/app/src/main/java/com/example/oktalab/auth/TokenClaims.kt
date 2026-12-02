package com.example.oktalab.auth

import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Step 19: read the claims of a JWT (ID token or Okta access token) for display and debugging.
 *
 * This does NOT verify the signature: the SDK validated the ID token, and the API (Day 5) validates the
 * access token. The app only reads claims, and never shows or logs the token itself.
 */
class TokenClaims private constructor(private val claims: JsonObject) {

    operator fun get(name: String): JsonElement? = claims[name]

    fun string(name: String): String? = (claims[name] as? JsonPrimitive)?.takeIf { it.isString }?.content

    fun long(name: String): Long? = (claims[name] as? JsonPrimitive)?.longOrNull

    /** "scp" (access token) as a list; Okta sends it as a JSON array. */
    fun scopes(): List<String> = when (val v = claims["scp"]) {
        is JsonArray -> v.mapNotNull { (it as? JsonPrimitive)?.content }
        is JsonPrimitive -> v.content.split(" ").filter { it.isNotBlank() }
        else -> emptyList()
    }

    /** Seconds until "exp" (negative = expired); null if the token has no exp. */
    fun secondsUntilExpiry(nowEpochSeconds: Long): Long? = long("exp")?.let { it - nowEpochSeconds }

    /** The claims worth showing in class, one per line, in a fixed order. */
    fun displayLines(names: List<String> = DISPLAY): List<String> =
        names.mapNotNull { n -> claims[n]?.let { "$n: ${render(it)}" } }

    companion object {
        val DISPLAY = listOf("iss", "aud", "sub", "cid", "uid", "scp", "amr", "groups", "auth_time", "iat", "exp")
        private val json = Json { ignoreUnknownKeys = true }

        /** Parses header.payload.signature; returns null for anything that isn't a 3-part JWT. */
        fun parse(jwt: String?): TokenClaims? {
            val parts = jwt?.split('.') ?: return null
            if (parts.size != 3) return null
            return runCatching {
                val payload = String(Base64.getUrlDecoder().decode(parts[1].padBase64()), Charsets.UTF_8)
                TokenClaims(json.parseToJsonElement(payload) as JsonObject)
            }.getOrNull()
        }

        private fun String.padBase64() = this + "=".repeat((4 - length % 4) % 4)

        private fun render(e: JsonElement): String = when (e) {
            is JsonArray -> e.joinToString(" ") { (it as? JsonPrimitive)?.content ?: it.toString() }
            is JsonPrimitive -> e.content
            else -> e.toString()
        }
    }
}
