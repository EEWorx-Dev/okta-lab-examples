package com.example.oktalab.auth

/**
 * Step 22 (Lab 7.4): Native SSO. App 1 signs in with scope "openid offline_access device_sso" and gets a
 * device_secret next to its tokens. App 2 (another native app from the same vendor on the same device)
 * exchanges app 1's id_token + device_secret for ITS OWN tokens at /token, with no browser and no prompt:
 *
 *   grant_type=urn:ietf:params:oauth:grant-type:token-exchange
 *   subject_token=<id_token>      subject_token_type=urn:ietf:params:oauth:token-type:id_token
 *   actor_token=<device_secret>   actor_token_type=urn:x-oath:params:oauth:token-type:device-secret
 *   client_id=<app 2>  scope=...  audience=api://orders
 *
 * The SDK's com.okta.oauth2.kmp.TokenExchangeFlow sends exactly this. This object holds the checks and
 * the parameter list (for teaching and tests); it never formats token values for display.
 */
object NativeSso {
    const val DEVICE_SSO = "device_sso"
    const val GRANT_TYPE = "urn:ietf:params:oauth:grant-type:token-exchange"
    const val SUBJECT_TOKEN_TYPE = "urn:ietf:params:oauth:token-type:id_token"
    const val ACTOR_TOKEN_TYPE = "urn:x-oath:params:oauth:token-type:device-secret"

    /** App 1 must ask for these at sign-in to receive a device_secret. */
    fun signInScopesFor(scopes: List<String>): List<String> =
        (scopes + listOf("openid", "offline_access", DEVICE_SSO)).distinct()

    /** Everything that must be true before the exchange can work; empty = ready. */
    fun precheck(
        signedInScopes: List<String>,
        hasIdToken: Boolean,
        hasDeviceSecret: Boolean,
        app1ClientId: String,
        app2ClientId: String,
    ): List<String> = buildList {
        if (app2ClientId.isBlank() || app2ClientId.contains("{")) add("Set sso2ClientId in local.properties ({px}-Lab Mobile 2's client ID).")
        else if (app2ClientId == app1ClientId) add("sso2ClientId must be a different native app than clientId.")
        if (DEVICE_SSO !in signedInScopes) add("Sign in again: the current tokens were issued without the device_sso scope.")
        if (!hasIdToken) add("No id_token stored (is openid in the scopes?).")
        if (!hasDeviceSecret) add("No device_secret: device_sso missing from the policy rule, or Native SSO isn't enabled for the org.")
    }

    /** The exact form the exchange posts (values passed in, never logged). */
    fun formParameters(idToken: String, deviceSecret: String, app2ClientId: String, scopes: List<String>, audience: String): Map<String, String> =
        linkedMapOf(
            "client_id" to app2ClientId,
            "grant_type" to GRANT_TYPE,
            "actor_token" to deviceSecret,
            "actor_token_type" to ACTOR_TOKEN_TYPE,
            "subject_token" to idToken,
            "subject_token_type" to SUBJECT_TOKEN_TYPE,
            "scope" to scopes.joinToString(" "),
            "audience" to audience,
        )

    /** Proof for the screen: app 2's access token carries app 2's client ID (cid) but the same user (sub). */
    fun describeResult(app1: TokenClaims?, app2: TokenClaims?): String {
        val sameUser = app1?.string("sub") != null && app1.string("sub") == app2?.string("sub")
        val ownClient = app2?.string("cid") != null && app2.string("cid") != app1?.string("cid")
        return "App 2 got its own tokens without a prompt.\n" +
            "  sub: ${app2?.string("sub")} (same user as app 1: $sameUser)\n" +
            "  cid: ${app2?.string("cid")} (different client from app 1: $ownClient)\n" +
            "  scp: ${app2?.scopes()?.joinToString(" ")}"
    }
}
