package com.example.oktalab.auth

import com.example.oktalab.auth.TokenClaimsTest.Companion.jwt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeSsoTest {
    @Test fun `sign-in scopes always include openid, offline_access and device_sso once`() {
        assertEquals(listOf("openid", "profile", "offline_access", "device_sso"),
            NativeSso.signInScopesFor(listOf("openid", "profile", "offline_access")))
    }

    @Test fun `ready when everything is present`() {
        assertEquals(emptyList<String>(),
            NativeSso.precheck(listOf("openid", "offline_access", "device_sso"), true, true, "app1", "app2"))
    }

    @Test fun `each missing piece is reported`() {
        val p = NativeSso.precheck(listOf("openid"), hasIdToken = false, hasDeviceSecret = false, app1ClientId = "app1", app2ClientId = "{MOBILE2_CLIENT_ID}")
        assertEquals(4, p.size)
        assertTrue(p.any { "sso2ClientId" in it })
        assertTrue(p.any { "device_sso scope" in it })
        assertTrue(p.any { "device_secret" in it })
        assertTrue(NativeSso.precheck(listOf("openid", "device_sso"), true, true, "same", "same").any { "different" in it })
    }

    @Test fun `form matches the Lab 7_4 curl`() {
        val f = NativeSso.formParameters("ID", "DS", "app2", listOf("openid", "offline_access"), "api://orders")
        assertEquals("urn:ietf:params:oauth:grant-type:token-exchange", f["grant_type"])
        assertEquals("DS", f["actor_token"])
        assertEquals("urn:x-oath:params:oauth:token-type:device-secret", f["actor_token_type"])
        assertEquals("ID", f["subject_token"])
        assertEquals("urn:ietf:params:oauth:token-type:id_token", f["subject_token_type"])
        assertEquals("openid offline_access", f["scope"])
        assertEquals("api://orders", f["audience"])
    }

    @Test fun `result shows same user, different client, and no token values`() {
        val a1 = jwt("""{"sub":"sam@example.com","cid":"app1","scp":["openid"]}""")
        val a2 = jwt("""{"sub":"sam@example.com","cid":"app2","scp":["openid","orders:read"]}""")
        val text = NativeSso.describeResult(TokenClaims.parse(a1), TokenClaims.parse(a2))
        assertTrue(text.contains("same user as app 1: true"))
        assertTrue(text.contains("different client from app 1: true"))
        assertTrue(!text.contains(a2))
    }
}
