package com.example.oktalab

import android.app.Application
import androidx.biometric.BiometricPrompt
import com.okta.authfoundation.AuthFoundation
import com.okta.authfoundation.client.OAuth2ClientBuilder
import com.okta.authfoundation.client.kmp.OAuth2Client
import com.okta.authfoundation.credential.kmp.AndroidTokenEncryptionHandler
import com.okta.authfoundation.credential.kmp.TokenCredentialManager
import com.okta.authfoundation.credential.kmp.storage.RoomDefaultCredentialIdStore
import com.okta.authfoundation.credential.kmp.storage.RoomTokenStorage
import com.okta.authfoundation.credential.kmp.storage.createTokenDatabase

/**
 * Okta setup for the lab app, using the current Kotlin Multiplatform ("kmp") APIs of
 * okta-mobile-kotlin (BOM 3.2.0). Same pattern as the SDK's own sample app (SampleApplication.kt).
 */
class LabApplication : Application() {
    companion object {
        lateinit var instance: LabApplication
            private set

        /** OAuth 2.0 / OIDC client for YOUR authorization server and native app (local.properties). */
        val client: OAuth2Client by lazy {
            OAuth2ClientBuilder.create(
                issuerUrl = BuildConfig.ISSUER,
                clientId = BuildConfig.CLIENT_ID,
                scope = BuildConfig.SCOPES.split(" "),
            ) {
                useIssuerUrlAsIs = true
            }.getOrThrow()
        }

        /**
         * Lab 7.3: with requireBiometric=true in local.properties the token key is biometric-gated.
         * userAuthenticationTimeout = 0 means a prompt for every decryption; try 5 for a 5-second window.
         */
        private val encryptionHandler: AndroidTokenEncryptionHandler by lazy {
            if (BuildConfig.REQUIRE_BIOMETRIC) {
                AndroidTokenEncryptionHandler(
                    requireBiometric = true,
                    userAuthenticationTimeout = 0,
                    promptInfo = BiometricPrompt.PromptInfo.Builder()
                        .setTitle("Okta Lab")
                        .setSubtitle("Unlock your stored tokens")
                        .setNegativeButtonText("Cancel")
                        .build()
                )
            } else {
                AndroidTokenEncryptionHandler()
            }
        }

        /** Encrypted token storage (Room + Android Keystore) and the default-credential pointer. */
        val credentials: TokenCredentialManager by lazy {
            val database = createTokenDatabase(instance)
            val storage = RoomTokenStorage(database, encryptionHandler, client.configuration)
            TokenCredentialManager(client, storage, RoomDefaultCredentialIdStore(database))
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        AuthFoundation.initializeAndroidContext(this)
    }
}
