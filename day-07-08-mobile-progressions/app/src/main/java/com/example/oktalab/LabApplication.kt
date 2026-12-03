package com.example.oktalab

import android.app.Application
import androidx.biometric.BiometricPrompt
import com.example.oktalab.config.LabConfig
import com.okta.authfoundation.AuthFoundation
import com.okta.authfoundation.client.OAuth2ClientBuilder
import com.okta.authfoundation.client.kmp.OAuth2Client
import com.okta.authfoundation.credential.kmp.AndroidTokenEncryptionHandler
import com.okta.authfoundation.credential.kmp.TokenCredentialManager
import com.okta.authfoundation.credential.kmp.storage.RoomDefaultCredentialIdStore
import com.okta.authfoundation.credential.kmp.storage.RoomTokenStorage
import com.okta.authfoundation.credential.kmp.storage.createTokenDatabase

/**
 * Step 19: Okta setup, same pattern as ../day07-android-signin and the SDK's SampleApplication.kt
 * (Kotlin Multiplatform "kmp" APIs of okta-mobile-kotlin, BOM 3.2.0).
 * Step 21: with requireBiometric=true the token key is biometric-gated (Lab 7.3).
 * Step 28: with signInMode=direct the app's client is the Lab Direct Auth app. Storage, refresh, revoke and the
 * biometric key are the same code; only the client ID changes (refresh tokens are bound to their client).
 */
class LabApplication : Application() {
    companion object {
        lateinit var instance: LabApplication
            private set

        val config: LabConfig by lazy { MainActivity.labConfig() }

        /** OAuth 2.0 / OIDC public client: issuer + client ID only, no secret (native app). */
        val client: OAuth2Client by lazy {
            OAuth2ClientBuilder.create(
                issuerUrl = config.issuer,
                clientId = config.activeClientId, // Step 28: Lab Mobile (browser) or Lab Direct Auth (direct)
                scope = config.scopes,
            ) {
                useIssuerUrlAsIs = true
            }.getOrThrow()
        }

        /**
         * Step 21: the Keystore key that encrypts the tokens. With requireBiometric=true it can only be used after
         * a fingerprint/face check; biometricTimeoutSeconds=0 means a prompt for every read (auth-per-use).
         * The key is created once: uninstall the app after changing these settings.
         */
        private val encryptionHandler: AndroidTokenEncryptionHandler by lazy {
            if (BuildConfig.REQUIRE_BIOMETRIC) {
                AndroidTokenEncryptionHandler(
                    requireBiometric = true,
                    userAuthenticationTimeout = BuildConfig.BIOMETRIC_TIMEOUT_SECONDS,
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

        private val database by lazy { createTokenDatabase(instance) }

        /** Encrypted token rows (Room). Kept so Step 21 can delete rows whose key was invalidated. */
        val storage: RoomTokenStorage by lazy { RoomTokenStorage(database, encryptionHandler, client.configuration) }

        /** Tokens are encrypted with an Android Keystore key and kept in a Room database. */
        val credentials: TokenCredentialManager by lazy {
            TokenCredentialManager(client, storage, RoomDefaultCredentialIdStore(database))
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        AuthFoundation.initializeAndroidContext(this)
    }
}
