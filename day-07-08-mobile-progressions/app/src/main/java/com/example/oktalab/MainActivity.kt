package com.example.oktalab

import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.biometric.BiometricManager
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.oktalab.api.OrdersApiClient
import com.example.oktalab.auth.BiometricPolicy
import com.example.oktalab.auth.NativeSso
import com.example.oktalab.auth.TokenClaims
import com.example.oktalab.config.LabConfig
import com.okta.authfoundation.BiometricAuthenticationException
import com.okta.authfoundation.BiometricExceptionDetails
import com.okta.authfoundation.client.OAuth2ClientBuilder
import com.okta.authfoundation.client.TokenInfo
import com.okta.authfoundation.credential.RevokeTokenType
import com.okta.authfoundation.credential.kmp.Credential
import com.okta.authfoundation.credential.kmp.TokenData
import com.okta.oauth2.kmp.TokenExchangeFlow
import com.okta.webauthenticationui.WebAuthentication
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/**
 * Step 18: one screen that reads and checks the configuration.
 * Step 19: browser sign-in (Authorization Code + PKCE in a Custom Tab), claims, and a basic sign-out.
 * Step 20: call the Day 5 orders API with the access token.
 * Step 21: biometric unlock of the stored tokens, with cancel / lockout / changed-biometrics handling.
 * Step 22: Native SSO token exchange for a second app (end of Day 7).
 */
class MainActivity : AppCompatActivity() {
    private lateinit var output: TextView
    private val config get() = LabApplication.config

    // Step 20: the API client asks for the current access token on every call (null = expired or signed out).
    private val ordersApi by lazy {
        OrdersApiClient(config.ordersApiBase, accessToken = {
            LabApplication.credentials.getDefault().getOrNull()?.accessTokenIfNotExpired()
        })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        padContentBelowSystemBars(findViewById(R.id.root))
        output = findViewById(R.id.output)

        val problems = config.validate()
        if (problems.isNotEmpty()) {
            show("Fix local.properties:\n- " + problems.joinToString("\n- "))
            return // nothing below may talk to Okta with a broken config
        }

        findViewById<Button>(R.id.signIn).setOnClickListener { signIn() }
        findViewById<Button>(R.id.claims).setOnClickListener { withCredential { showClaims(it) } }
        findViewById<Button>(R.id.whoami).setOnClickListener { lifecycleScope.launch { show("/whoami\n" + ordersApi.whoami().describe()) } }
        findViewById<Button>(R.id.orders).setOnClickListener { lifecycleScope.launch { show("/api/orders\n" + ordersApi.listOrders().describe()) } }
        findViewById<Button>(R.id.unlock).setOnClickListener { unlock() }
        findViewById<Button>(R.id.resetLocal).setOnClickListener { resetLocalTokens() }
        findViewById<Button>(R.id.nativeSso).setOnClickListener { withCredential { nativeSso(it) } }
        findViewById<Button>(R.id.signOut).setOnClickListener { withCredential { signOut(it) } }

        unlock() // reading the stored credential shows the biometric prompt when requireBiometric=true
    }

    // Step 21: read the stored credential; with requireBiometric=true this is where the prompt appears.
    private fun unlock() {
        lifecycleScope.launch {
            val gate = if (BuildConfig.REQUIRE_BIOMETRIC) {
                val readiness = BiometricPolicy.readiness(
                    BiometricManager.from(this@MainActivity).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                )
                "Biometric gate ON (${BiometricPolicy.describeTimeout(BuildConfig.BIOMETRIC_TIMEOUT_SECONDS)}). ${readiness.message}\n"
            } else "Biometric gate OFF (requireBiometric=false).\n"
            LabApplication.credentials.getDefault().fold(
                onSuccess = { stored ->
                    show(gate + if (stored == null) "Signed out.\n\n${config.summary()}" else "Unlocked. Signed in, scopes: ${stored.scope()}")
                },
                onFailure = { error -> show(gate + BiometricPolicy.classify(error, biometricErrorCode(error)).advice) }
            )
        }
    }

    private fun biometricErrorCode(error: Throwable): Int? =
        generateSequence(error) { it.cause }.filterIsInstance<BiometricAuthenticationException>().firstOrNull()
            ?.let { (it.biometricExceptionDetails as? BiometricExceptionDetails.OnAuthenticationError)?.errorCode }

    /** After the biometric set changes the tokens can't be decrypted: remove them locally (Okta still has the session). */
    private fun resetLocalTokens() {
        lifecycleScope.launch {
            val ids = LabApplication.storage.allIds().getOrDefault(emptyList())
            ids.forEach { LabApplication.storage.remove(it) }
            LabApplication.credentials.setDefault(null)
            show("Removed ${ids.size} stored credential(s) from this device. Sign in again.")
        }
    }

    // Step 19: the SDK builds the /authorize URL with state, nonce and a PKCE code_challenge (S256),
    // opens it in a Custom Tab, receives com.example.oktalab:/login?code=..., and redeems the code with
    // the code_verifier. No client secret exists anywhere in this app.
    private fun signIn() {
        lifecycleScope.launch {
            show("Opening the Okta sign-in page...")
            WebAuthentication(LabApplication.client).login(
                context = this@MainActivity,
                redirectUrl = config.signInRedirectUri,
                scope = config.scopes,
            ).fold(
                onFailure = { show("Sign-in failed: ${it.message}") },
                onSuccess = { tokens ->
                    val credential = LabApplication.credentials.store(tokens.toTokenData()).getOrThrow()
                    LabApplication.credentials.setDefault(credential)
                    show("Signed in. Scopes: ${credential.scope()}\n" +
                        "Access token expires in ${tokens.expiresIn} s, refresh token: ${tokens.refreshToken != null}")
                }
            )
        }
    }

    // Step 22: exchange app 1's id_token + device_secret for app 2's own tokens (Lab 7.4, no browser).
    private suspend fun nativeSso(credential: Credential) {
        val app2ClientId = BuildConfig.SSO2_CLIENT_ID
        val problems = NativeSso.precheck(
            signedInScopes = credential.scope(),
            hasIdToken = credential.token.idToken != null,
            hasDeviceSecret = credential.token.deviceSecret != null,
            app1ClientId = config.clientId,
            app2ClientId = app2ClientId,
        )
        if (problems.isNotEmpty()) {
            show("Native SSO not ready:\n- " + problems.joinToString("\n- "))
            return
        }
        val app2 = OAuth2ClientBuilder.create(config.issuer, app2ClientId, listOf("openid", "offline_access", "orders:read")) { useIssuerUrlAsIs = true }.getOrThrow()
        TokenExchangeFlow(app2).start(
            idToken = credential.token.idToken!!,
            deviceSecret = credential.token.deviceSecret!!,
            scope = listOf("openid", "offline_access", "orders:read"),
            audience = BuildConfig.AUDIENCE,
        ).fold(
            // App 2's tokens stay in memory here; a real second app keeps them in its own encrypted storage.
            onSuccess = { show(NativeSso.describeResult(TokenClaims.parse(credential.token.accessToken), TokenClaims.parse(it.accessToken))) },
            onFailure = { show("Token exchange failed: ${it.message}\n(Token Exchange grant on both apps and in the policy rule? device_sso allowed?)") }
        )
    }

    private suspend fun showClaims(credential: Credential) {
        val now = System.currentTimeMillis() / 1000
        val access = TokenClaims.parse(credential.token.accessToken)
        val id = TokenClaims.parse(credential.token.idToken)
        val text = buildString {
            appendLine("Access token claims (expires in ${access?.secondsUntilExpiry(now)} s):")
            access?.displayLines()?.forEach { appendLine("  $it") }
            appendLine("ID token claims:")
            id?.displayLines()?.forEach { appendLine("  $it") }
            credential.getUserInfo().fold(
                onSuccess = { info ->
                    appendLine("/userinfo:")
                    info.deserializeClaims(JsonObject.serializer()).forEach { (k, v) -> appendLine("  $k: $v") }
                },
                onFailure = { appendLine("/userinfo failed: ${it.message}") }
            )
        }
        show(text)
    }

    private suspend fun signOut(credential: Credential) {
        // Step 19 keeps it simple; Step 25 turns this into an ordered, verified SignOutPlan.
        credential.token.idToken?.let { idToken ->
            WebAuthentication(LabApplication.client).logoutOfBrowser(this, config.signOutRedirectUri, idToken)
        }
        credential.revokeToken(RevokeTokenType.REFRESH_TOKEN)
        credential.deleteAsync()
        show("Signed out.")
    }

    private fun withCredential(block: suspend (Credential) -> Unit) {
        lifecycleScope.launch {
            val credential = LabApplication.credentials.getDefault().getOrNull()
            if (credential == null) show("Sign in first.") else block(credential)
        }
    }

    private fun show(text: String) {
        output.text = text
    }

    companion object {
        fun labConfig() = LabConfig(
            issuer = BuildConfig.ISSUER,
            clientId = BuildConfig.CLIENT_ID,
            signInRedirectUri = BuildConfig.SIGN_IN_REDIRECT_URI,
            signOutRedirectUri = BuildConfig.SIGN_OUT_REDIRECT_URI,
            scopes = LabConfig.parseScopes(BuildConfig.SCOPES),
            ordersApiBase = BuildConfig.ORDERS_API_BASE,
        )

        /** Same conversion as the SDK sample's SampleHelper.toTokenData(). */
        fun TokenInfo.toTokenData(): TokenData {
            val configuration = LabApplication.client.configuration
            return TokenData(
                id = id,
                tokenType = tokenType,
                expiresIn = expiresIn,
                accessToken = accessToken,
                scope = scope,
                refreshToken = refreshToken,
                idToken = idToken,
                deviceSecret = deviceSecret,
                issuedTokenType = issuedTokenType,
                configuration = configuration,
                issuedAt = configuration.clock.currentTimeEpochSecond()
            )
        }
    }
}
