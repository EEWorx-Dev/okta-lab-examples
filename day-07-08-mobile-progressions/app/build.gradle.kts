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
    }

    buildFeatures { buildConfig = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")

    // JVM unit tests (no emulator): sh gradlew testDebugUnitTest
    testImplementation("junit:junit:4.13.2")
}
