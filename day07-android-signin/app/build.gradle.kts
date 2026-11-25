import java.util.Properties

plugins {
    id("com.android.application")
}

// Values come from local.properties (git-ignored); see local.properties.example.
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun local(key: String, default: String = ""): String = localProps.getProperty(key, default)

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

        buildConfigField("String", "ISSUER", "\"${local("issuer")}\"")
        buildConfigField("String", "CLIENT_ID", "\"${local("clientId")}\"")
        buildConfigField("String", "SIGN_IN_REDIRECT_URI", "\"$signInRedirectUri\"")
        buildConfigField("String", "SIGN_OUT_REDIRECT_URI", "\"${local("signOutRedirectUri", "com.example.oktalab:/logout")}\"")
        buildConfigField("String", "SCOPES", "\"openid profile email offline_access\"")
        buildConfigField("boolean", "REQUIRE_BIOMETRIC", local("requireBiometric", "false"))

        // web-authentication-ui registers the redirect activity for this scheme.
        manifestPlaceholders["webAuthenticationRedirectScheme"] = signInRedirectUri.substringBefore(":")
    }

    buildFeatures { buildConfig = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // Okta Mobile Kotlin SDK, versions aligned by the BOM (3.2.0 = auth-foundation 3.2.0,
    // oauth2 3.2.0, web-authentication-ui 3.1.1).
    implementation(platform("com.okta.kotlin:bom:3.2.0"))
    implementation("com.okta.kotlin:auth-foundation")
    implementation("com.okta.kotlin:oauth2")
    implementation("com.okta.kotlin:web-authentication-ui")

    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")
    implementation("androidx.biometric:biometric:1.4.0-alpha07") // same version the SDK builds against
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0") // reading /userinfo claims
}
