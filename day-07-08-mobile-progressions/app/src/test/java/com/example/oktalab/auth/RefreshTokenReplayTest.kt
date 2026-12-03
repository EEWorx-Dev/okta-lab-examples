package com.example.oktalab.auth

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RefreshTokenReplayTest {
    private lateinit var server: MockWebServer

    @Before fun start() { server = MockWebServer(); server.start() }
    @After fun stop() { server.close() }

    @Test fun `posts a public-client refresh_token grant and reports reuse detection`() = runBlocking {
        server.enqueue(MockResponse.Builder().code(400)
            .body("""{"error":"invalid_grant","error_description":"The refresh token is invalid or expired."}""").build())
        val result = RefreshTokenReplay().replay(server.url("/oauth2/aus1/v1/token").toString(), "0oaNative", "OLD-RT", "openid offline_access")
        val form = server.takeRequest().body!!.utf8()
        assertTrue(form.contains("grant_type=refresh_token"))
        assertTrue(form.contains("client_id=0oaNative"))
        assertTrue(!form.contains("client_secret"))
        assertTrue(result.rejected)
        assertTrue(result.describe().contains("detect_reuse"))
    }

    @Test fun `a 200 means rotation is off or still in the grace period, and no token is returned`() = runBlocking {
        server.enqueue(MockResponse.Builder().code(200).body("""{"access_token":"x","refresh_token":"y"}""").build())
        val result = RefreshTokenReplay().replay(server.url("/t").toString(), "c", "OLD", "openid")
        assertEquals(RefreshTokenReplay.Result(200, null, null), result)
        assertTrue(result.describe().contains("ACCEPTED"))
    }

    @Test fun `token endpoint of a custom authorization server`() {
        assertEquals("https://x.okta.com/oauth2/aus1/v1/token", RefreshTokenReplay.tokenEndpointFor("https://x.okta.com/oauth2/aus1/"))
    }
}
