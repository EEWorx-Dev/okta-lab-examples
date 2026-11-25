package com.example.oktalab

import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.okta.authfoundation.client.OAuth2ClientResult
import com.okta.authfoundation.client.TokenInfo
import com.okta.authfoundation.credential.RevokeTokenType
import com.okta.authfoundation.credential.kmp.Credential
import com.okta.authfoundation.credential.kmp.TokenData
import com.okta.webauthenticationui.WebAuthentication
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/**
 * Browser (Chrome Custom Tab / Auth Tab) sign-in with Authorization Code + PKCE, then the token
 * lifecycle: read claims from /userinfo, refresh, and a clean sign-out.
 */
class MainActivity : AppCompatActivity() {
    private lateinit var output: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        output = findViewById(R.id.output)

        findViewById<Button>(R.id.signIn).setOnClickListener { signIn() }
        findViewById<Button>(R.id.userInfo).setOnClickListener { withCredential { showUserInfo(it) } }
        findViewById<Button>(R.id.refresh).setOnClickListener { withCredential { refresh(it) } }
        findViewById<Button>(R.id.signOut).setOnClickListener { withCredential { signOut(it) } }

        lifecycleScope.launch {
            // Reading the stored credential triggers the biometric prompt when requireBiometric=true.
            val stored = LabApplication.credentials.getDefault().getOrNull()
            show(if (stored == null) "Signed out." else "Signed in (stored credential found). Scopes: ${stored.scope()}")
        }
    }

    private fun signIn() {
        lifecycleScope.launch {
            show("Opening the Okta sign-in page...")
            when (val result = WebAuthentication(LabApplication.client).login(
                context = this@MainActivity,
                redirectUrl = BuildConfig.SIGN_IN_REDIRECT_URI,
                extraRequestParameters = emptyMap(),
                scope = BuildConfig.SCOPES
            )) {
                is OAuth2ClientResult.Error -> show("Sign-in failed: ${result.exception.message}")
                is OAuth2ClientResult.Success -> {
                    val credential = LabApplication.credentials.store(result.result.toTokenData()).getOrThrow()
                    LabApplication.credentials.setDefault(credential)
                    show("Signed in. Scopes: ${credential.scope()}\nAccess token expires in ${result.result.expiresIn} s")
                }
            }
        }
    }

    private suspend fun showUserInfo(credential: Credential) {
        credential.getUserInfo().fold(
            onSuccess = { info ->
                val claims = info.deserializeClaims(JsonObject.serializer())
                show(claims.entries.joinToString("\n") { "${it.key}: ${it.value}" })
            },
            onFailure = { show("/userinfo failed: ${it.message}") }
        )
    }

    private suspend fun refresh(credential: Credential) {
        // refreshToken() returns a NEW snapshot; the old Credential object is stale afterwards.
        credential.refreshToken().fold(
            onSuccess = { show("Refreshed. New access token expires in ${it.token.expiresIn} s") },
            onFailure = { show("Refresh failed (sign in again if this is invalid_grant): ${it.message}") }
        )
    }

    private suspend fun signOut(credential: Credential) {
        // 1. End the Okta browser session (needs the ID token and a registered sign-out redirect URI).
        credential.token.idToken?.let { idToken ->
            WebAuthentication(LabApplication.client).logoutOfBrowser(
                context = this,
                redirectUrl = BuildConfig.SIGN_OUT_REDIRECT_URI,
                idToken = idToken
            )
        }
        // 2. Revoke the refresh token at Okta, 3. delete the local copy.
        credential.revokeToken(RevokeTokenType.REFRESH_TOKEN)
        credential.deleteAsync()
        show("Signed out: browser session ended, refresh token revoked, stored credential deleted.")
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

    /** Same conversion as the SDK sample's SampleHelper.toTokenData(). */
    private fun TokenInfo.toTokenData(): TokenData {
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
