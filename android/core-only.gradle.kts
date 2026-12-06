// Root build used with `-PcoreOnly`: the pure Kotlin core, without the Android Gradle plugin or Google's Maven.
plugins {
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}
