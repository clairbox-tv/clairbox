pluginManagement {
    repositories {
        gradlePluginPortal()
        google()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "clairbox-android"

include(":core")

// The phone app needs the Android Gradle plugin and Google's Maven repository. `-PcoreOnly` builds and tests the pure
// Kotlin core without them.
if (providers.gradleProperty("coreOnly").isPresent) {
    rootProject.buildFileName = "core-only.gradle.kts"
} else {
    include(":app")
}
