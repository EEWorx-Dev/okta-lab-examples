package com.example.oktalab

import com.okta.authfoundation.client.OAuth2ClientBuilder
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Okta Kotlin SDK's OAuth2ClientBuilder strips the path from issuerUrl unless
 * useIssuerUrlAsIs is true (or authorizationServerId is set). Without that, authorize
 * goes to the org AS (/oauth2/v1/authorize) and custom scopes such as orders:read
 * fail with invalid_scope.
 */
class IssuerUrlTest {
    @Test
    fun customAuthorizationServerPathIsKept() {
        val issuer = "https://trial-9871328.okta.com/oauth2/aus1aar5e2ue7vQNB698"
        val client = OAuth2ClientBuilder.create(
            issuerUrl = issuer,
            clientId = "unit-test",
            scope = listOf("openid"),
        ) { useIssuerUrlAsIs = true }.getOrThrow()
        assertTrue(
            "issuerUrl must keep the custom authorization server path, not strip it to the org: " +
                client.configuration.issuerUrl,
            client.configuration.issuerUrl.contains("/oauth2/aus1aar5e2ue7vQNB698"),
        )
    }
}
