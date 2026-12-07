plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

/**
 * Store screenshots (`src/storeScreenshots`): Paparazzi draws the real screens with fixed states on the JVM. They are
 * left out of every other build, so that the usual unit tests, lint and APKs never see Paparazzi. They are on when a
 * Paparazzi task is asked for (`./gradlew :app:recordPaparazziPlayDebug`) or with `-Pclairbox.screenshots`.
 */
val storeScreenshots = providers.gradleProperty("clairbox.screenshots").isPresent ||
    gradle.startParameter.taskNames.any { it.contains("Paparazzi") }
if (storeScreenshots) {
    pluginManager.apply("app.cash.paparazzi")
}

android {
    namespace = "tv.clairbox.android"
    compileSdk = 36

    defaultConfig {
        applicationId = "tv.clairbox.android"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    flavorDimensions += "edition"
    productFlavors {
        // Google Play: store pages only, no downloaded APK, Play edition of the signed catalog.
        create("play") {
            dimension = "edition"
            buildConfigField("String", "CATALOG_EDITION", "\"PLAY\"")
        }
        // Sideloaded build: the whole catalog. APK installs stay on the desktop app for now.
        create("full") {
            dimension = "edition"
            applicationIdSuffix = ".full"
            buildConfigField("String", "CATALOG_EDITION", "\"FULL\"")
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
                "META-INF/versions/17/OSGI-INF/MANIFEST.MF",
                "META-INF/versions/9/module-info.class",
                "META-INF/{AL2.0,LGPL2.1}",
                "META-INF/DEPENDENCIES",
            )
            // The BouncyCastle jars (prov, tls, pkix, util) all carry the same licence file: keep one.
            pickFirsts += setOf("META-INF/LICENSE.md")
        }
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    if (storeScreenshots) {
        sourceSets.getByName("test").kotlin.srcDir("src/storeScreenshots/kotlin")
    }
}

/**
 * Copies the signed catalog of the repository (`catalog/catalog.json` and its `.minisig`) into the app's assets, under
 * `catalog/`. The files are never duplicated in git: the app always ships the catalog of the commit it is built from.
 */
abstract class CopySignedCatalog : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val catalogFiles: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val target = outputDir.get().asFile.resolve("catalog")
        target.deleteRecursively()
        target.mkdirs()
        catalogFiles.files.forEach { file ->
            require(file.isFile) { "Missing catalog file: $file" }
            file.copyTo(target.resolve(file.name), overwrite = true)
        }
    }
}

val copySignedCatalog = tasks.register<CopySignedCatalog>("copySignedCatalog") {
    val catalogDir = rootProject.layout.projectDirectory.dir("../catalog")
    catalogFiles.from(catalogDir.file("catalog.json"), catalogDir.file("catalog.json.minisig"))
    outputDir.set(layout.buildDirectory.dir("generated/signedCatalog"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(copySignedCatalog, CopySignedCatalog::outputDir)
    }
}

dependencies {
    implementation(project(":core"))

    implementation(libs.coroutines.android)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.core)
    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit4)
    testImplementation(libs.coroutines.test)
}
