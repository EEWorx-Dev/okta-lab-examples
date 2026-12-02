package com.example.oktalab.config

import java.net.URI

/**
 * Step 18: every Okta value the app needs, in one place, checked before anything talks to Okta.
 *
 * Pure Kotlin (no Android types) so it runs in a JVM unit test. The values come from BuildConfig,
 * which app/build.gradle.kts fills from local.properties.
 */
data class LabConfig(
    val issuer: String,
    val clientId: String,
    val signInRedirectUri: String,
    val signOutRedirectUri: String,
    val scopes: List<String>,
    val ordersApiBase: String,
) {
    /** The custom URI scheme Android must route back to this app (com.example.oktalab). */
    val redirectScheme: String get() = signInRedirectUri.substringBefore(":")

    /** Problems a participant must fix in local.properties; empty means the config is usable. */
    fun validate(): List<String> = buildList {
        if (issuer.isBlank() || issuer.contains("{")) add("issuer is missing: set it in local.properties")
        else {
            if (!issuer.startsWith("https://")) add("issuer must start with https://")
            if (!issuer.contains("/oauth2/")) add("issuer must be an authorization server URL (https://{domain}/oauth2/{id})")
            if (issuer.endsWith("/")) add("issuer must not end with /")
        }
        if (clientId.isBlank() || clientId.contains("{")) add("clientId is missing: copy the Client ID of your native app")
        if (!isCustomSchemeUri(signInRedirectUri)) add("signInRedirectUri must use a custom scheme, e.g. com.example.oktalab:/login")
        if (!isCustomSchemeUri(signOutRedirectUri)) add("signOutRedirectUri must use a custom scheme, e.g. com.example.oktalab:/logout")
        else if (signOutRedirectUri.substringBefore(":") != redirectScheme) add("sign-in and sign-out redirect URIs must share one scheme")
        if ("openid" !in scopes) add("scopes must include openid")
        if (!ordersApiBase.startsWith("https://")) add("ordersApiBase must start with https://")
    }

    /** A short, safe summary for the screen: no tokens, and the client ID is not a secret. */
    fun summary(): String = """
        issuer:   $issuer
        clientId: $clientId
        redirect: $signInRedirectUri
        scopes:   ${scopes.joinToString(" ")}
        API:      $ordersApiBase
    """.trimIndent()

    companion object {
        fun parseScopes(raw: String): List<String> = raw.split(" ", ",").map { it.trim() }.filter { it.isNotEmpty() }.distinct()

        /** Reverse-domain custom scheme ("com.example.oktalab:/login"), never http(s). */
        fun isCustomSchemeUri(value: String): Boolean {
            val scheme = runCatching { URI(value).scheme }.getOrNull() ?: return false
            return scheme.contains('.') && scheme != "http" && scheme != "https" && value.startsWith("$scheme:/")
        }
    }
}
