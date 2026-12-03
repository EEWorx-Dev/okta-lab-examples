package com.example.oktalab.auth

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DirectAuthClientTest {
    private lateinit var server: MockWebServer
    private val slept = mutableListOf<Long>()

    @Before fun start() { server = MockWebServer(); server.start() }
    @After fun stop() { server.close() }

    private fun client() = DirectAuthClient(server.url("/oauth2").toString(), "0oaDirect", sleep = { slept += it })
    private fun json(code: Int, body: String) = MockResponse.Builder().code(code).body(body).build()

    @Test fun `password grant returns mfa_required with an mfa_token`() = runBlocking {
        server.enqueue(json(403, """{"error":"mfa_required","error_description":"MFA required","mfa_token":"MFA-T"}"""))
        val step = client().password("sam@example.com", "pw")
        val req = server.takeRequest()
        assertEquals("/oauth2/v1/token", req.url.encodedPath)
        val form = req.body!!.utf8()
        assertTrue(form.contains("grant_type=password"))
        assertTrue(form.contains("client_id=0oaDirect"))
        assertFalse(form.contains("client_secret"))
        assertEquals(DirectAuthStep.MfaRequired("MFA-T"), step)
        assertFalse(step.toString().contains("MFA-T"))
    }

    @Test fun `push challenge, two pending polls, then tokens`() = runBlocking {
        server.enqueue(json(200, """{"challenge_type":"http://auth0.com/oauth/grant-type/mfa-oob","oob_code":"OOB","interval":5,"expires_in":120,"binding_method":"transfer","binding_code":"42"}"""))
        server.enqueue(json(400, """{"error":"authorization_pending"}"""))
        server.enqueue(json(400, """{"error":"authorization_pending"}"""))
        server.enqueue(json(200, """{"token_type":"Bearer","access_token":"AT","id_token":"IDT","expires_in":3600,"scope":"openid profile"}"""))
        val c = client()
        val challenge = c.challengePush("MFA-T") as DirectAuthStep.Challenge
        assertEquals("42", challenge.bindingCode)
        assertTrue(challenge.describe().contains("pick 42"))
        val chReq = server.takeRequest()
        assertEquals("/oauth2/v1/challenge", chReq.url.encodedPath)
        assertTrue(chReq.body!!.utf8().contains("channel_hint=push"))

        var pendings = 0
        val done = c.waitForPush("MFA-T", challenge) { pendings = it }
        assertTrue(done is DirectAuthStep.Tokens)
        assertEquals(2, pendings)
        assertEquals(listOf(5000L, 5000L, 5000L), slept)
        assertFalse((done as DirectAuthStep.Tokens).tokens.toString().contains("AT"))
    }

    @Test fun `slow_down adds five seconds to the interval`() = runBlocking {
        server.enqueue(json(400, """{"error":"slow_down"}"""))
        server.enqueue(json(200, """{"access_token":"AT","expires_in":60}"""))
        client().waitForPush("M", DirectAuthStep.Challenge("OOB", 5, 120, null, null))
        assertEquals(listOf(5000L, 10000L), slept)
    }

    @Test fun `an unanswered push expires`() = runBlocking {
        repeat(3) { server.enqueue(json(400, """{"error":"authorization_pending"}""")) }
        val step = client().waitForPush("M", DirectAuthStep.Challenge("OOB", 5, 15, null, null))
        assertEquals("expired_token", (step as DirectAuthStep.Failed).error)
    }

    @Test fun `otp grant succeeds or fails with invalid_grant`() = runBlocking {
        server.enqueue(json(200, """{"access_token":"AT","expires_in":60}"""))
        server.enqueue(json(400, """{"error":"invalid_grant","error_description":"The credentials provided were invalid."}"""))
        assertTrue(client().otp("M", "123456") is DirectAuthStep.Tokens)
        assertTrue(server.takeRequest().body!!.utf8().contains("grant_type=http%3A%2F%2Fauth0.com%2Foauth%2Fgrant-type%2Fmfa-otp"))
        assertEquals("invalid_grant", (client().otp("M", "000000") as DirectAuthStep.Failed).error)
    }

    @Test fun `policy denial gets a hint`() {
        val step = DirectAuthClient.interpret(400, """{"error":"invalid_grant","error_description":"Resource owner password credentials authentication denied by sign on policy."}""")
        assertTrue(step.describe().contains("No enrolled second factor"))
    }

    @Test fun `non JSON answers are reported`() {
        assertEquals("invalid_response", (DirectAuthClient.interpret(502, "<html>") as DirectAuthStep.Failed).error)
    }

    // Step 26: the issuer (Orders server) as the base URL, and the app's own scopes.
    @Test fun `password goes to the Orders server token endpoint with the app scopes`() = runBlocking {
        server.enqueue(json(403, """{"error":"mfa_required","mfa_token":"MFA-T"}"""))
        val issuer = server.url("/oauth2/ausOrders").toString()
        val scope = DirectAuthClient.scopeFor(listOf("openid", "profile", "offline_access", "orders:read", "device_sso"))
        DirectAuthClient(issuer, "0oaDirect").password("sam@example.com", "pw", scope)
        val req = server.takeRequest()
        assertEquals("/oauth2/ausOrders/v1/token", req.url.encodedPath)
        assertTrue(req.body!!.utf8().contains("scope=openid+profile+offline_access+orders%3Aread"))
        assertFalse(req.body!!.utf8().contains("device_sso"))
    }

    @Test fun `an incomplete form never reaches Okta`() {
        assertTrue(DirectAuthClient.checkInput("{DA_CLIENT_ID}", "sam", "pw")!!.contains("directAuthClientId"))
        assertTrue(DirectAuthClient.checkInput("0oaDirect", " ", "pw")!!.contains("username"))
        assertTrue(DirectAuthClient.checkInput("0oaDirect", "sam", "")!!.contains("password"))
        assertEquals(null, DirectAuthClient.checkInput("0oaDirect", "sam", "pw"))
    }
}
