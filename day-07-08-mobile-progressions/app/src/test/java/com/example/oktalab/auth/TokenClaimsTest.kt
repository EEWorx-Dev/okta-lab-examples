package com.example.oktalab.auth

import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TokenClaimsTest {
    companion object {
        /** An unsigned test JWT; the signature part is a dummy (TokenClaims never verifies it). */
        fun jwt(payloadJson: String): String {
            val enc = Base64.getUrlEncoder().withoutPadding()
            return enc.encodeToString("""{"alg":"RS256","kid":"test"}""".toByteArray()) + "." +
                enc.encodeToString(payloadJson.toByteArray()) + ".c2ln"
        }
    }

    private val access = jwt(
        """{"iss":"https://example.okta.com/oauth2/aus123","aud":"api://orders","sub":"sam@example.com",
           "cid":"0oaNative","scp":["openid","orders:read"],"iat":1000,"exp":4600,"groups":["Customers"]}"""
    )

    @Test fun `reads string, number and scope claims`() {
        val c = TokenClaims.parse(access)!!
        assertEquals("api://orders", c.string("aud"))
        assertEquals("sam@example.com", c.string("sub"))
        assertEquals(4600L, c.long("exp"))
        assertEquals(listOf("openid", "orders:read"), c.scopes())
    }

    @Test fun `seconds until expiry`() {
        val c = TokenClaims.parse(access)!!
        assertEquals(600L, c.secondsUntilExpiry(4000))
        assertEquals(-400L, c.secondsUntilExpiry(5000))
    }

    @Test fun `display lines use a fixed order and render arrays`() {
        val lines = TokenClaims.parse(access)!!.displayLines()
        assertEquals("iss: https://example.okta.com/oauth2/aus123", lines.first())
        assertTrue("scp: openid orders:read" in lines)
        assertTrue("groups: Customers" in lines)
    }

    @Test fun `space separated scp also works`() {
        assertEquals(listOf("a", "b"), TokenClaims.parse(jwt("""{"scp":"a b"}"""))!!.scopes())
    }

    @Test fun `not a JWT gives null`() {
        assertNull(TokenClaims.parse(null))
        assertNull(TokenClaims.parse("opaque-refresh-token"))
        assertNull(TokenClaims.parse("a.%%%.c"))
    }
}
