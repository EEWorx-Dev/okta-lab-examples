// Android Gradle Plugin 9.x compiles Kotlin itself (built-in Kotlin), so the app module applies no
// kotlin-android plugin. The Okta SDK 3.2.0 is built with Kotlin 2.4, so we pin the Kotlin Gradle
// plugin AGP uses to 2.4.x here; AGP's bundled default Kotlin (2.2) can't read the SDK's metadata.
plugins {
    id("com.android.application") version "9.4.1" apply false
    id("org.jetbrains.kotlin.android") version "2.4.20" apply false
}
