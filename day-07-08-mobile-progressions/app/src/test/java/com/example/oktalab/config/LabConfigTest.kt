package com.example.oktalab.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LabConfigTest {
    private val good = LabConfig(
        issuer = "https://example.okta.com/oauth2/aus123",
        clientId = "0oaNativeApp",
        signInRedirectUri = "com.example.oktalab:/login",
        signOutRedirectUri = "com.example.oktalab:/logout",
        scopes = LabConfig.parseScopes("openid profile email offline_access orders:read"),
        ordersApiBase = "https://api.okta-lab.eeworx.dev",
    )

    @Test fun `a complete config has no problems`() {
        assertEquals(emptyList<String>(), good.validate())
        assertEquals("com.example.oktalab", good.redirectScheme)
    }

    @Test fun `placeholders from the example file are reported`() {
        val problems = good.copy(issuer = "https://{yourOktaDomain}/oauth2/{ordersAuthServerId}", clientId = "{MOBILE_CLIENT_ID}").validate()
        assertTrue(problems.any { it.startsWith("issuer is missing") })
        assertTrue(problems.any { it.startsWith("clientId is missing") })
    }

    @Test fun `issuer must be an https authorization server URL`() {
        assertTrue(good.copy(issuer = "http://example.okta.com/oauth2/aus123").validate().any { "https" in it })
        assertTrue(good.copy(issuer = "https://example.okta.com").validate().any { "/oauth2/" in it })
        assertTrue(good.copy(issuer = "https://example.okta.com/oauth2/default/").validate().any { "end with /" in it })
    }

    @Test fun `redirect URIs must be custom schemes, not web URLs`() {
        assertTrue(LabConfig.isCustomSchemeUri("com.example.oktalab:/login"))
        assertFalse(LabConfig.isCustomSchemeUri("https://example.com/login"))
        assertFalse(LabConfig.isCustomSchemeUri("oktalab:/login")) // not reverse-domain
        assertTrue(good.copy(signInRedirectUri = "https://localhost/cb").validate().any { "signInRedirectUri" in it })
        assertTrue(good.copy(signOutRedirectUri = "com.other.app:/logout").validate().any { "share one scheme" in it })
    }

    @Test fun `openid is required and scopes are de-duplicated`() {
        assertEquals(listOf("openid", "profile"), LabConfig.parseScopes(" openid  profile,openid "))
        assertTrue(good.copy(scopes = listOf("profile")).validate().any { "openid" in it })
    }

    @Test fun `summary never contains anything that looks like a token`() {
        val s = good.summary()
        assertTrue(s.contains("0oaNativeApp"))
        assertFalse(s.contains("eyJ"))
    }

    // Step 28: who signs in decides which client the whole app (storage, refresh, revoke) uses.
    @Test fun `direct mode uses the Direct Auth client and needs its ID`() {
        assertEquals("0oaNativeApp", good.activeClientId)
        val direct = good.copy(signInMode = SignInMode.parse("direct"), directAuthClientId = "0oaDirect")
        assertEquals("0oaDirect", direct.activeClientId)
        assertEquals(emptyList<String>(), direct.validate())
        assertTrue(direct.copy(directAuthClientId = "{DA_CLIENT_ID}").validate().any { it.contains("directAuthClientId") })
        assertEquals(SignInMode.BROWSER, SignInMode.parse(""))
        assertEquals(SignInMode.DIRECT, SignInMode.parse(" Direct "))
    }
}
