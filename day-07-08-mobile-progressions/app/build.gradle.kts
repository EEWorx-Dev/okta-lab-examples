import java.util.Properties

plugins {
    id("com.android.application")
}

// Values come from local.properties (git-ignored); see local.properties.example.
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun local(key: String, default: String = ""): String = localProps.getProperty(key, default).trim()
fun str(value: String) = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

val signInRedirectUri = local("signInRedirectUri", "com.example.oktalab:/login")

android {
    namespace = "com.example.oktalab"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.example.oktalab"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        // Step 18: every Okta value is a BuildConfig field, checked at startup by LabConfig.validate().
        buildConfigField("String", "ISSUER", str(local("issuer")))
        buildConfigField("String", "CLIENT_ID", str(local("clientId")))
        buildConfigField("String", "SIGN_IN_REDIRECT_URI", str(signInRedirectUri))
        buildConfigField("String", "SIGN_OUT_REDIRECT_URI", str(local("signOutRedirectUri", "com.example.oktalab:/logout")))
        buildConfigField("String", "SCOPES", str(local("scopes", "openid profile email offline_access orders:read")))
        buildConfigField("String", "ORDERS_API_BASE", str(local("ordersApiBase", "https://api.okta-lab.eeworx.dev")))

        // Step 21: biometric gate for the stored tokens (Lab 7.3).
        buildConfigField("boolean", "REQUIRE_BIOMETRIC", local("requireBiometric", "false"))
        buildConfigField("int", "BIOMETRIC_TIMEOUT_SECONDS", local("biometricTimeoutSeconds", "0"))

        // Step 22: Native SSO (Lab 7.4): a second native app and the audience its tokens are for.
        buildConfigField("String", "SSO2_CLIENT_ID", str(local("sso2ClientId")))
        buildConfigField("String", "AUDIENCE", str(local("audience", "api://orders")))

        // Step 24: Direct Authentication (Lab 8.2) with its own native app.
        // Step 26: by default it talks to the SAME authorization server as the browser sign-in (the Orders server,
        // issuer), so its access token has aud=api://orders and the Day 5 API accepts it. Set directAuthBaseUrl to
        // https://{yourOktaDomain}/oauth2 only to compare with the org authorization server (Step 24's original setup).
        buildConfigField("String", "DIRECT_AUTH_BASE_URL", str(local("directAuthBaseUrl", local("issuer"))))
        buildConfigField("String", "DIRECT_AUTH_CLIENT_ID", str(local("directAuthClientId")))
        // Step 28: signInMode=direct makes Direct Auth THE sign-in: its tokens go into the same encrypted storage.
        buildConfigField("String", "SIGN_IN_MODE", str(local("signInMode", "browser")))

        // Step 19: web-authentication-ui registers the redirect activity for this scheme (com.example.oktalab).
        manifestPlaceholders["webAuthenticationRedirectScheme"] = signInRedirectUri.substringBefore(":")
    }

    buildFeatures { buildConfig = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // Step 19: Okta Mobile Kotlin SDK, versions aligned by the BOM (3.2.0 = auth-foundation 3.2.0,
    // oauth2 3.2.0, web-authentication-ui 3.1.1). Same set as ../day07-android-signin.
    implementation(platform("com.okta.kotlin:bom:3.2.0"))
    implementation("com.okta.kotlin:auth-foundation")
    implementation("com.okta.kotlin:oauth2")
    implementation("com.okta.kotlin:web-authentication-ui")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0") // reading claims

    // Step 20: plain OkHttp for the orders API (the same version the Okta SDK already pulls in).
    implementation("com.squareup.okhttp3:okhttp:5.4.0")

    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")
    implementation("androidx.biometric:biometric:1.4.0-alpha07") // Step 21; same version the SDK builds against

    // JVM unit tests (no emulator): sh gradlew testDebugUnitTest
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver3:5.4.0") // Step 20: fake orders API in tests
}
