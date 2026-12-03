package com.example.oktalab

import android.app.Application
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
                clientId = config.clientId,
                scope = config.scopes,
            ) {
                useIssuerUrlAsIs = true
            }.getOrThrow()
        }

        /** Tokens are encrypted with an Android Keystore key and kept in a Room database. */
        val credentials: TokenCredentialManager by lazy {
            val database = createTokenDatabase(instance)
            val storage = RoomTokenStorage(database, AndroidTokenEncryptionHandler(), client.configuration)
            TokenCredentialManager(client, storage, RoomDefaultCredentialIdStore(database))
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        AuthFoundation.initializeAndroidContext(this)
    }
}
