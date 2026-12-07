// Every plugin is declared once here so that all modules share one class loader: the Android Gradle plugin's built-in
// Kotlin support must see the same Kotlin Gradle plugin as `:core`. `-PcoreOnly` uses core-only.gradle.kts instead
// (see settings.gradle.kts), which never resolves the Android Gradle plugin.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.paparazzi) apply false
}
