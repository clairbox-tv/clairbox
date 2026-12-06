// Kotlin plugins are declared once here so that every module shares the same Kotlin Gradle plugin. The Android Gradle
// plugin is only declared by `:app`, so `-PcoreOnly` never resolves it.
plugins {
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
