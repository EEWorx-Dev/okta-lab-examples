package com.example.oktalab.auth

import com.example.oktalab.auth.DirectAuthErrors.Stage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Step 29: the error bodies below are the ones the lab org returned (descriptions copied from live answers). */
class DirectAuthErrorsTest {
    @Test fun `wrong password asks to try again from the start`() {
        val e = DirectAuthErrors.explain(Stage.PASSWORD, "invalid_grant", "The credentials provided were invalid.")
        assertTrue(e.message.contains("Wrong username or password"))
        assertTrue(e.systemLog.contains("invalid_password_credentials"))
        assertTrue(e.restart)
    }

    @Test fun `wrong code keeps the mfa_token for another try`() {
        val e = DirectAuthErrors.explain(Stage.OTP, "invalid_grant", "The 'otp' provided is either empty or incorrect. Use the correct OTP and try again.")
        assertTrue(e.message.contains("next code"))
        assertTrue(e.systemLog.contains("direct_auth_invalid_otp"))
        assertFalse(e.restart)
    }

    @Test fun `an expired or used mfa_token means start over`() {
        val e = DirectAuthErrors.explain(Stage.OTP, "access_denied", "'xyz' has expired. Use a new 'mfa_token' and try again.")
        assertTrue(e.restart)
        assertTrue(e.message.contains("password again"))
    }

    @Test fun `a scope the policy rule does not allow is a policy failure, not a password problem`() {
        val e = DirectAuthErrors.explain(Stage.OTP, "access_denied", "Policy evaluation failed for this request, please check the policy configurations.")
        assertTrue(e.fix.contains("Access Policies"))
        assertTrue(e.systemLog.contains("no_matching_policy"))
    }

    @Test fun `push without Okta Verify points to the code`() {
        val e = DirectAuthErrors.explain(Stage.PUSH, "access_denied",
            "The required authenticator cannot be used. Check if it is required by policy and the user is enrolled in the authenticator and try again.")
        assertTrue(e.message.contains("6-digit code"))
        assertFalse(e.restart)
    }

    @Test fun `polling states do not restart`() {
        assertFalse(DirectAuthErrors.explain(Stage.PUSH, "authorization_pending", null).restart)
        assertFalse(DirectAuthErrors.explain(Stage.PUSH, "slow_down", null).restart)
        assertTrue(DirectAuthErrors.explain(Stage.PUSH, "expired_token", null).restart)
    }

    @Test fun `setup mistakes name the setting to fix`() {
        assertTrue(DirectAuthErrors.explain(Stage.PASSWORD, "unauthorized_client", "The client is not authorized to use the provided grant type.").fix.contains("Grant type"))
        assertTrue(DirectAuthErrors.explain(Stage.PASSWORD, "invalid_client", "Invalid value for 'client_id' parameter.").fix.contains("directAuthClientId"))
    }

    @Test fun `an unknown client in Okta's API error shape is read as invalid_client`() {
        val step = DirectAuthClient.interpret(400, """{"errorCode":"invalid_client","errorSummary":"Invalid value for 'client_id' parameter.","errorCauses":[]}""")
        assertEquals(DirectAuthStep.Failed("invalid_client", "Invalid value for 'client_id' parameter."), step)
    }
}
