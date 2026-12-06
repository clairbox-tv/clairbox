plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        allWarningsAsErrors.set(true)
        explicitApi()
    }
}

dependencies {
    implementation(libs.coroutines.core)
    implementation(libs.serialization.json)
    implementation(libs.bouncycastle)
    // TLS 1.3 for wireless debugging (Android 8 and 9 have no TLS 1.3), used through its low-level API only.
    implementation(libs.bouncycastle.tls)
    implementation(libs.bouncycastle.pkix)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.coroutines.test)
    testImplementation(kotlin("test"))
    testRuntimeOnly(libs.junit.launcher)
}

tasks.test {
    useJUnitPlatform()
    // The real signed catalog of the repository, verified by the catalog tests.
    val catalogDir = rootProject.projectDir.resolve("../catalog")
    inputs.dir(catalogDir).withPropertyName("catalogDir").withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("clairbox.catalogDir", catalogDir.absolutePath)
}
