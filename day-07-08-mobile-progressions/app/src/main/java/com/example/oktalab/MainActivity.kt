package com.example.oktalab

import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.biometric.BiometricManager
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.oktalab.api.ApiResult
import com.example.oktalab.api.OrdersApiClient
import com.example.oktalab.auth.BiometricPolicy
import com.example.oktalab.auth.CapstoneState
import com.example.oktalab.auth.SignOutPlan
import com.example.oktalab.auth.DirectAuthClient
import com.example.oktalab.auth.DirectAuthErrors
import com.example.oktalab.auth.DirectAuthStep
import com.example.oktalab.auth.NativeSso
import com.example.oktalab.auth.PendingMfa
import com.example.oktalab.auth.RefreshOutcome
import com.example.oktalab.auth.RefreshTokenReplay
import com.example.oktalab.auth.TokenKeeper
import com.example.oktalab.auth.TokenClaims
import com.example.oktalab.config.LabConfig
import com.example.oktalab.config.SignInMode
import com.example.oktalab.auth.TokenSet
import com.okta.authfoundation.BiometricAuthenticationException
import com.okta.authfoundation.BiometricExceptionDetails
import com.okta.authfoundation.client.OAuth2ClientBuilder
import com.okta.authfoundation.client.OAuth2ClientResult
import com.okta.authfoundation.client.TokenInfo
import com.okta.authfoundation.credential.RevokeTokenType
import com.okta.authfoundation.credential.kmp.Credential
import com.okta.authfoundation.credential.kmp.TokenData
import com.okta.oauth2.kmp.TokenExchangeFlow
import com.okta.webauthenticationui.WebAuthentication
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/**
 * Step 18: one screen that reads and checks the configuration.
 * Step 19: browser sign-in (Authorization Code + PKCE in a Custom Tab), claims, and a basic sign-out.
 * Step 20: call the Day 5 orders API with the access token.
 * Step 21: biometric unlock of the stored tokens, with cancel / lockout / changed-biometrics handling.
 * Step 22: Native SSO token exchange for a second app (end of Day 7).
 * Step 23: refresh before expiry with rotation, single-flight refresh, 401 retry, reuse-detection demo.
 * Step 24: Direct Authentication: password, then Okta Verify push (polling) or a one-time code.
 * Step 25: capstone wiring: checklist and a verified, ordered sign-out (Lab 8.3).
 * Step 26: Direct Auth against the Orders server (same issuer and scopes as the browser sign-in).
 * Step 27: MFA step-up in the app with a one-time code; the mfa_token stays in memory and expires.
 * Step 28: signInMode=direct: Direct Auth tokens go into the same encrypted storage, so the API calls, TokenKeeper,
 *          biometric lock and sign-out of Steps 20-25 work unchanged. The browser is out of the sign-in path.
 */
class MainActivity : AppCompatActivity() {
    private lateinit var output: TextView
    private val config get() = LabApplication.config

    // Step 23: the old refresh token, kept in memory ONLY for the reuse-detection demo. Never shown or logged.
    private var previousRefreshToken: String? = null

    // Step 23: one TokenKeeper for the whole screen: refresh before expiry, one refresh at a time.
    private val keeper by lazy {
        TokenKeeper(
            current = {
                LabApplication.credentials.getDefault().getOrNull()?.let { c ->
                    TokenKeeper.Snapshot(
                        accessToken = c.token.accessToken,
                        expiresAtEpochSeconds = TokenClaims.parse(c.token.accessToken)?.long("exp"),
                        hasRefreshToken = c.token.refreshToken != null,
                    )
                }
            },
            doRefresh = { refreshWithOkta() },
            onSignInRequired = { reason ->
                LabApplication.credentials.getDefault().getOrNull()?.deleteAsync()
                show("Sign in again: $reason")
            },
        )
    }

    // Step 25: what the capstone checklist has seen in this session.
    private var sawRotation = false
    private var ordersApiOk = false
    private var cleanSignOut = false

    // Step 24: Direct Authentication state for the current attempt (memory only, never shown).
    private val directAuth by lazy { DirectAuthClient(BuildConfig.DIRECT_AUTH_BASE_URL, BuildConfig.DIRECT_AUTH_CLIENT_ID) }
    // Step 27: the pending second factor (mfa_token + when it arrived). Memory only.
    private var pendingMfa: PendingMfa? = null
    private fun nowSeconds() = System.currentTimeMillis() / 1000

    // Step 20: the API client asks for a token on every call; since Step 23 that is the keeper.
    private val ordersApi by lazy { OrdersApiClient(config.ordersApiBase, accessToken = { keeper.accessToken() }) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        padContentBelowSystemBars(findViewById(R.id.root))
        output = findViewById(R.id.output)

        val problems = config.validate()
        if (problems.isNotEmpty()) {
            show("Fix local.properties:\n- " + problems.joinToString("\n- "))
            return // nothing below may talk to Okta with a broken config
        }

        findViewById<Button>(R.id.signIn).setOnClickListener { signIn() }
        findViewById<Button>(R.id.claims).setOnClickListener { withCredential { showClaims(it) } }
        findViewById<Button>(R.id.whoami).setOnClickListener { callApi(OrdersApiClient.WHOAMI_PATH) { ordersApi.whoami() } }
        findViewById<Button>(R.id.orders).setOnClickListener { callApi("/api/orders") { ordersApi.listOrders() } }
        findViewById<Button>(R.id.unlock).setOnClickListener { unlock() }
        findViewById<Button>(R.id.resetLocal).setOnClickListener { resetLocalTokens() }
        findViewById<Button>(R.id.nativeSso).setOnClickListener { withCredential { nativeSso(it) } }
        findViewById<Button>(R.id.refreshNow).setOnClickListener { lifecycleScope.launch { show(describe(keeper.refresh())) } }
        findViewById<Button>(R.id.refreshBurst).setOnClickListener { refreshBurst() }
        findViewById<Button>(R.id.replayOld).setOnClickListener { replayOldRefreshToken() }
        findViewById<Button>(R.id.daPasswordSubmit).setOnClickListener { directAuthPassword() }
        findViewById<Button>(R.id.daPush).setOnClickListener { directAuthPush() }
        findViewById<Button>(R.id.daOtpSubmit).setOnClickListener { directAuthOtp() }
        findViewById<Button>(R.id.signOut).setOnClickListener { withCredential { signOut(it) } }
        findViewById<Button>(R.id.capstone).setOnClickListener { showCapstone() }

        unlock() // reading the stored credential shows the biometric prompt when requireBiometric=true
    }

    // Step 21: read the stored credential; with requireBiometric=true this is where the prompt appears.
    private fun unlock() {
        lifecycleScope.launch {
            val gate = if (BuildConfig.REQUIRE_BIOMETRIC) {
                val readiness = BiometricPolicy.readiness(
                    BiometricManager.from(this@MainActivity).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                )
                "Biometric gate ON (${BiometricPolicy.describeTimeout(BuildConfig.BIOMETRIC_TIMEOUT_SECONDS)}). ${readiness.message}\n"
            } else "Biometric gate OFF (requireBiometric=false).\n"
            LabApplication.credentials.getDefault().fold(
                onSuccess = { stored ->
                    show(gate + if (stored == null) "Signed out.\n\n${config.summary()}" else "Unlocked. Signed in, scopes: ${stored.scope()}")
                },
                onFailure = { error -> show(gate + BiometricPolicy.classify(error, biometricErrorCode(error)).advice) }
            )
        }
    }

    private fun biometricErrorCode(error: Throwable): Int? =
        generateSequence(error) { it.cause }.filterIsInstance<BiometricAuthenticationException>().firstOrNull()
            ?.let { (it.biometricExceptionDetails as? BiometricExceptionDetails.OnAuthenticationError)?.errorCode }

    /** After the biometric set changes the tokens can't be decrypted: remove them locally (Okta still has the session). */
    private fun resetLocalTokens() {
        lifecycleScope.launch {
            val ids = LabApplication.storage.allIds().getOrDefault(emptyList())
            ids.forEach { LabApplication.storage.remove(it) }
            LabApplication.credentials.setDefault(null)
            show("Removed ${ids.size} stored credential(s) from this device. Sign in again.")
        }
    }

    // Step 19: the SDK builds the /authorize URL with state, nonce and a PKCE code_challenge (S256),
    // opens it in a Custom Tab, receives com.example.oktalab:/login?code=..., and redeems the code with
    // the code_verifier. No client secret exists anywhere in this app.
    private fun signIn() {
        if (config.signInMode == SignInMode.DIRECT) {
            // Step 28: this build signs in inside the app; the browser is not in the sign-in path any more.
            return show("This build signs in inside the app (signInMode=direct): use the username/password form below.")
        }
        lifecycleScope.launch {
            show("Opening the Okta sign-in page...")
            WebAuthentication(LabApplication.client).login(
                context = this@MainActivity,
                redirectUrl = config.signInRedirectUri,
                scope = config.scopes,
            ).fold(
                onFailure = { show("Sign-in failed: ${it.message}") },
                onSuccess = { tokens ->
                    LabApplication.credentials.store(tokens.toTokenData()).fold(
                        onFailure = { error ->
                            show(
                                "Okta issued tokens, but the app could not store them: ${error.message}\n" +
                                    BiometricPolicy.classify(error, biometricErrorCode(error)).advice +
                                    "\nIf you changed requireBiometric, uninstall the app, reinstall, and sign in again."
                            )
                        },
                        onSuccess = { credential ->
                            LabApplication.credentials.setDefault(credential)
                            show("Signed in. Scopes: ${credential.scope()}\n" +
                                "Access token expires in ${tokens.expiresIn} s, refresh token: ${tokens.refreshToken != null}")
                        }
                    )
                }
            )
        }
    }

    // Step 22: exchange app 1's id_token + device_secret for app 2's own tokens (Lab 7.4, no browser).
    private suspend fun nativeSso(credential: Credential) {
        val app2ClientId = BuildConfig.SSO2_CLIENT_ID
        val problems = NativeSso.precheck(
            signedInScopes = credential.scope(),
            hasIdToken = credential.token.idToken != null,
            hasDeviceSecret = credential.token.deviceSecret != null,
            app1ClientId = config.clientId,
            app2ClientId = app2ClientId,
        )
        if (problems.isNotEmpty()) {
            show("Native SSO not ready:\n- " + problems.joinToString("\n- "))
            return
        }
        val app2 = OAuth2ClientBuilder.create(config.issuer, app2ClientId, listOf("openid", "offline_access", "orders:read")) { useIssuerUrlAsIs = true }.getOrThrow()
        TokenExchangeFlow(app2).start(
            idToken = credential.token.idToken!!,
            deviceSecret = credential.token.deviceSecret!!,
            scope = listOf("openid", "offline_access", "orders:read"),
            audience = BuildConfig.AUDIENCE,
        ).fold(
            // App 2's tokens stay in memory here; a real second app keeps them in its own encrypted storage.
            onSuccess = { show(NativeSso.describeResult(TokenClaims.parse(credential.token.accessToken), TokenClaims.parse(it.accessToken))) },
            onFailure = { show("Token exchange failed: ${it.message}\n(Token Exchange grant on both apps and in the policy rule? device_sso allowed?)") }
        )
    }

    // Step 23: API calls go through the keeper: fresh token first, and on 401 one refresh + one retry.
    private fun callApi(label: String, call: suspend () -> ApiResult) {
        lifecycleScope.launch {
            val result = keeper.callWithRetry({ it is ApiResult.Unauthorized }) { call() }
            if (result is ApiResult.Ok) ordersApiOk = true
            show("$label\n" + result.describe())
        }
    }

    /** The one place that refreshes with Okta. With rotation on, the refresh token changes every time. */
    private suspend fun refreshWithOkta(): RefreshOutcome {
        val credential = LabApplication.credentials.getDefault().getOrNull()
            ?: return RefreshOutcome.SignInRequired("no stored credential")
        val old = credential.token.refreshToken ?: return RefreshOutcome.SignInRequired("no refresh token (offline_access missing?)")
        return credential.refreshToken().fold(
            onSuccess = { fresh ->
                previousRefreshToken = old
                val rotated = TokenKeeper.fingerprint(old) != TokenKeeper.fingerprint(fresh.token.refreshToken)
                if (rotated) sawRotation = true
                RefreshOutcome.Refreshed(rotated = rotated, expiresIn = fresh.token.expiresIn)
            },
            onFailure = { e ->
                val http = generateSequence(e) { it.cause }.filterIsInstance<OAuth2ClientResult.Error.HttpResponseException>().firstOrNull()
                TokenKeeper.classify(http?.responseCode, http?.error, http?.errorDescription ?: e.message)
            }
        )
    }

    private fun describe(outcome: RefreshOutcome): String = when (outcome) {
        is RefreshOutcome.Refreshed -> "Refreshed (#${keeper.refreshCount}). New access token for ${outcome.expiresIn} s. " +
            "Refresh token rotated: ${if (outcome.rotated) "yes" else "no (rotation off?)"}"
        is RefreshOutcome.SignInRequired -> "Sign in again: ${outcome.reason}"
        is RefreshOutcome.Failed -> "Refresh failed: ${outcome.message}"
    }

    /** Five refreshes started together: the keeper sends ONE to Okta and all five share the result. */
    private fun refreshBurst() {
        lifecycleScope.launch {
            val before = keeper.refreshCount
            val seen = keeper.generationNow
            val outcomes = (1..5).map { async { keeper.refresh(seen) } }.awaitAll()
            show("5 callers, ${keeper.refreshCount - before} refresh sent to Okta.\n" + describe(outcomes.first()))
        }
    }

    /** Lab 8.1 in the app: present the previous (rotated-out) refresh token again, like a thief would. */
    private fun replayOldRefreshToken() {
        lifecycleScope.launch {
            val old = previousRefreshToken
            if (old == null) {
                show("Tap Refresh now first, so there is an old refresh token to reuse.")
                return@launch
            }
            val result = runCatching {
                RefreshTokenReplay().replay(RefreshTokenReplay.tokenEndpointFor(config.issuer), config.activeClientId, old, config.scopes.joinToString(" "))
            }
            show(result.fold({ it.describe() + "\nNow tap Refresh now: it should fail with invalid_grant." }, { "Replay failed: ${it.message}" }))
        }
    }

    // Step 24: Direct Authentication. Each button is one call from Lab 8.2's curl script.
    // Step 26: against the Orders server (issuer), with the app's own scopes, and the form checked first.
    private fun directAuthPassword() {
        val username = findViewById<EditText>(R.id.daUsername).text.toString().trim()
        val passwordField = findViewById<EditText>(R.id.daPassword)
        val password = passwordField.text.toString()
        passwordField.text.clear() // don't keep the password on screen
        DirectAuthClient.checkInput(BuildConfig.DIRECT_AUTH_CLIENT_ID, username, password)?.let { return show(it) }
        show("Checking your password with Okta (no browser)...")
        lifecycleScope.launch { handleDirectAuth(directAuth.password(username, password, directAuthScope), DirectAuthErrors.Stage.PASSWORD) }
    }

    /** Step 26: same scopes as the browser sign-in (minus device_sso), so the token works on the same API calls. */
    private val directAuthScope get() = DirectAuthClient.scopeFor(config.scopes)

    /** Step 27: the mfa_token, or null after telling the user why there is none (never sent, or expired). */
    private fun usableMfaToken(): String? {
        val pending = pendingMfa ?: return null.also { show("Enter username and password first.") }
        return pending.tokenOrNull(nowSeconds()) ?: null.also {
            pendingMfa = null
            show("The MFA step expired (mfa_token is valid about 5 minutes). Enter your password again.")
        }
    }

    private fun directAuthPush() {
        val token = usableMfaToken() ?: return
        lifecycleScope.launch {
            when (val challenge = directAuth.challengePush(token)) {
                is DirectAuthStep.Challenge -> {
                    show(challenge.describe())
                    handleDirectAuth(directAuth.waitForPush(token, challenge, directAuthScope) { n -> show(challenge.describe() + "\nStill waiting (poll $n)...") }, DirectAuthErrors.Stage.PUSH)
                }
                else -> handleDirectAuth(challenge, DirectAuthErrors.Stage.PUSH)
            }
        }
    }

    // Step 27: the second factor in the app: a 6-digit code (TOTP) from Google Authenticator or Okta Verify.
    private fun directAuthOtp() {
        val field = findViewById<EditText>(R.id.daOtp)
        val code = field.text.toString().trim()
        PendingMfa.checkOtp(code)?.let { return show(it) } // a typo costs no request
        val token = usableMfaToken() ?: return
        field.text.clear()
        show("Verifying the code with Okta...")
        lifecycleScope.launch { handleDirectAuth(directAuth.otp(token, code, directAuthScope), DirectAuthErrors.Stage.OTP) }
    }

    private fun handleDirectAuth(step: DirectAuthStep, stage: DirectAuthErrors.Stage) {
        when (step) {
            is DirectAuthStep.MfaRequired -> {
                pendingMfa = PendingMfa(step.mfaToken, nowSeconds())
                return show(PendingMfa.prompt(PendingMfa.LIFETIME_SECONDS))
            }
            is DirectAuthStep.Tokens -> {
                pendingMfa = null
                if (config.signInMode == SignInMode.DIRECT) return storeDirectAuthTokens(step.tokens)
            }
            // Step 29: explain the failure in words, and start over only when the mfa_token is dead.
            is DirectAuthStep.Failed -> {
                val why = DirectAuthErrors.explain(stage, step.error, step.description)
                if (why.restart) pendingMfa = null
                return show("${why.describe()}\n($stage: ${step.error})")
            }
            else -> Unit
        }
        val extra = (step as? DirectAuthStep.Tokens)?.tokens?.idToken?.let { idt ->
            // amr shows how the user authenticated, e.g. "pwd mfa okv" after password + Okta Verify.
            "\nID token: " + TokenClaims.parse(idt)?.displayLines(listOf("sub", "amr", "auth_time"))?.joinToString(", ")
        } ?: ""
        show(step.describe() + extra)
    }

    /**
     * Step 28: Direct Auth tokens become the app's credential, exactly like the browser sign-in's tokens in Step 19:
     * encrypted with the (biometric) Keystore key, set as default, refreshed by the TokenKeeper, used by the API client.
     */
    private fun storeDirectAuthTokens(tokens: TokenSet) {
        lifecycleScope.launch {
            LabApplication.credentials.store(tokens.toTokenData()).fold(
                onFailure = { error ->
                    show(
                        "Okta issued tokens, but the app could not store them: ${error.message}\n" +
                            BiometricPolicy.classify(error, biometricErrorCode(error)).advice
                    )
                },
                onSuccess = { credential ->
                    LabApplication.credentials.setDefault(credential)
                    val id = TokenClaims.parse(tokens.idToken)?.displayLines(listOf("sub", "amr"))?.joinToString(", ")
                    show("Signed in WITHOUT a browser. Scopes: ${credential.scope()}\n" +
                        "Access token expires in ${tokens.expiresIn} s, refresh token: ${tokens.refreshToken != null}\n" +
                        "ID token: $id\nNow try orders-api, Refresh now, or Show token claims: same buttons as Day 7.")
                }
            )
        }
    }

    private suspend fun showClaims(credential: Credential) {
        val now = System.currentTimeMillis() / 1000
        val access = TokenClaims.parse(credential.token.accessToken)
        val id = TokenClaims.parse(credential.token.idToken)
        val text = buildString {
            appendLine("Access token claims (expires in ${access?.secondsUntilExpiry(now)} s):")
            access?.displayLines()?.forEach { appendLine("  $it") }
            appendLine("ID token claims:")
            id?.displayLines()?.forEach { appendLine("  $it") }
            credential.getUserInfo().fold(
                onSuccess = { info ->
                    appendLine("/userinfo:")
                    info.deserializeClaims(JsonObject.serializer()).forEach { (k, v) -> appendLine("  $k: $v") }
                },
                onFailure = { appendLine("/userinfo failed: ${it.message}") }
            )
        }
        show(text)
    }

    // Step 25: the capstone sign-out. Order matters, the local delete always runs, and the result is verified.
    private suspend fun signOut(credential: Credential) {
        val direct = config.signInMode == SignInMode.DIRECT
        val results = SignOutPlan(
            browserSkipReason = if (direct) "skipped: signed in without a browser (Direct Auth)" else "skipped: no ID token",
            endBrowserSession = if (direct) null else credential.token.idToken?.let { idToken ->
                {
                    when (val r = WebAuthentication(LabApplication.client).logoutOfBrowser(this, config.signOutRedirectUri, idToken)) {
                        is OAuth2ClientResult.Success -> Result.success(Unit)
                        is OAuth2ClientResult.Error -> Result.failure(r.exception)
                    }
                }
            },
            revokeRefreshToken = credential.token.refreshToken?.let { { credential.revokeToken(RevokeTokenType.REFRESH_TOKEN) } },
            deleteLocal = {
                credential.deleteAsync().also { LabApplication.credentials.setDefault(null) }
            },
            isSignedOut = { LabApplication.credentials.getDefault().getOrNull() == null },
        ).run()
        previousRefreshToken = null
        pendingMfa = null
        cleanSignOut = results.all { it.ok }
        show(SignOutPlan.describe(results))
    }

    private fun showCapstone() {
        lifecycleScope.launch {
            val stored = LabApplication.credentials.getDefault().getOrNull()
            val amr = TokenClaims.parse(stored?.token?.idToken)?.get("amr")?.toString()
                ?.trim('[', ']')?.split(',')?.map { it.trim().trim('"') }?.filter { it.isNotEmpty() } ?: emptyList()
            val state = CapstoneState(
                signedIn = stored != null || cleanSignOut,
                biometricGate = BuildConfig.REQUIRE_BIOMETRIC,
                sawRotation = sawRotation,
                amr = amr,
                ordersApiOk = ordersApiOk,
                cleanSignOut = cleanSignOut,
                embedded = config.signInMode == SignInMode.DIRECT,
            )
            show("Capstone (Lab 8.3)\n" + state.describe() +
                "\n\nDebug round: if a step breaks after your partner changes Okta, read the error first, then the System Log.")
        }
    }

    private fun withCredential(block: suspend (Credential) -> Unit) {
        lifecycleScope.launch {
            val credential = LabApplication.credentials.getDefault().getOrNull()
            if (credential == null) show("Sign in first.") else block(credential)
        }
    }

    private fun show(text: String) {
        output.text = text
    }

    companion object {
        fun labConfig() = LabConfig(
            issuer = BuildConfig.ISSUER,
            clientId = BuildConfig.CLIENT_ID,
            signInRedirectUri = BuildConfig.SIGN_IN_REDIRECT_URI,
            signOutRedirectUri = BuildConfig.SIGN_OUT_REDIRECT_URI,
            scopes = LabConfig.parseScopes(BuildConfig.SCOPES),
            ordersApiBase = BuildConfig.ORDERS_API_BASE,
            signInMode = SignInMode.parse(BuildConfig.SIGN_IN_MODE),
            directAuthClientId = BuildConfig.DIRECT_AUTH_CLIENT_ID,
        )

        /**
         * Step 28: Direct Auth tokens in the SDK's TokenData, with the app client's configuration (Lab Direct Auth in
         * direct mode), so credential.refreshToken() and revokeToken() use the client that owns the refresh token.
         */
        fun TokenSet.toTokenData(): TokenData {
            val configuration = LabApplication.client.configuration
            return TokenData(
                id = java.util.UUID.randomUUID().toString(),
                tokenType = "Bearer",
                expiresIn = expiresIn,
                accessToken = accessToken,
                scope = scope,
                refreshToken = refreshToken,
                idToken = idToken,
                deviceSecret = null,
                issuedTokenType = null,
                configuration = configuration,
                issuedAt = configuration.clock.currentTimeEpochSecond()
            )
        }

        /** Same conversion as the SDK sample's SampleHelper.toTokenData(). */
        fun TokenInfo.toTokenData(): TokenData {
            val configuration = LabApplication.client.configuration
            return TokenData(
                id = id,
                tokenType = tokenType,
                expiresIn = expiresIn,
                accessToken = accessToken,
                scope = scope,
                refreshToken = refreshToken,
                idToken = idToken,
                deviceSecret = deviceSecret,
                issuedTokenType = issuedTokenType,
                configuration = configuration,
                issuedAt = configuration.clock.currentTimeEpochSecond()
            )
        }
    }
}
