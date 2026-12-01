// Same toolchain as ../day07-android-signin: Android Gradle Plugin 9.x compiles Kotlin itself (built-in Kotlin),
// and the Kotlin Gradle plugin is pinned to 2.4.x because the Okta SDK 3.2.0 (added in Step 19) is built with Kotlin 2.4.
plugins {
    id("com.android.application") version "9.4.1" apply false
    id("org.jetbrains.kotlin.android") version "2.4.20" apply false
}
