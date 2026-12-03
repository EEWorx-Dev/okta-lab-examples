package com.example.oktalab.api

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OrdersApiClientTest {
    private lateinit var server: MockWebServer

    @Before fun start() { server = MockWebServer(); server.start() }
    @After fun stop() { server.close() }

    private fun client(token: String? = "test-access-token") =
        OrdersApiClient(server.url("/").toString(), accessToken = { token })

    @Test fun `sends the access token as a Bearer header and pretty prints JSON`() = runBlocking {
        server.enqueue(MockResponse.Builder().code(200).body("""{"name":"sam@example.com","scopes":["SCOPE_orders:read"]}""").build())
        val result = client().whoami()
        val request = server.takeRequest()
        assertEquals("/api/authz/whoami", request.url.encodedPath)
        assertEquals("Bearer test-access-token", request.headers["Authorization"])
        assertTrue(result is ApiResult.Ok)
        assertTrue((result as ApiResult.Ok).body.contains("\n"))
    }

    @Test fun `401 is explained from WWW-Authenticate and never echoes the token`() = runBlocking {
        server.enqueue(MockResponse.Builder().code(401)
            .addHeader("WWW-Authenticate", """Bearer error="invalid_token", error_description="Jwt expired"""").build())
        val result = client().listOrders()
        assertEquals(ApiResult.Unauthorized(BearerChallenge("invalid_token", "Jwt expired", null)), result)
        assertTrue(!result.describe().contains("test-access-token"))
    }

    @Test fun `403 insufficient_scope names the missing scope`() = runBlocking {
        server.enqueue(MockResponse.Builder().code(403)
            .addHeader("WWW-Authenticate", """Bearer error="insufficient_scope", scope="orders:read"""").build())
        val result = client().listOrders()
        assertTrue(result is ApiResult.Forbidden)
        assertTrue(result.describe().contains("needs scope orders:read"))
    }

    @Test fun `no token means no request`() = runBlocking {
        assertEquals(ApiResult.NoToken, client(token = null).whoami())
        assertEquals(0, server.requestCount)
    }

    @Test fun `network failure is reported, not thrown`() = runBlocking {
        val dead = OrdersApiClient("http://127.0.0.1:1", accessToken = { "t" })
        assertTrue(dead.whoami() is ApiResult.NetworkError)
    }

    @Test fun `bearer challenge parser handles missing and non-bearer headers`() {
        assertEquals(BearerChallenge(null, null, null), BearerChallenge.parse(null))
        assertEquals(BearerChallenge(null, null, null), BearerChallenge.parse("Basic realm=\"x\""))
        assertEquals("invalid_token", BearerChallenge.parse("Bearer error=\"invalid_token\"").error)
    }
}
