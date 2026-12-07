import java.io.File
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

/**
 * The only version to edit for a release (`docs/ANDROID_RELEASE.md`): MAJOR.MINOR.PATCH. The Play `versionCode` is
 * derived from it, so the two never disagree.
 */
val appVersionName = "1.0.0"

/**
 * `versionCode` = MAJOR × 10000 + MINOR × 100 + PATCH: 1.0.0 → 10000, 1.2.3 → 10203. MINOR and PATCH stay below 100 so
 * that a higher version always gets a higher code, and Google Play caps the code at 2100000000.
 */
fun versionCodeOf(versionName: String): Int {
    val match = Regex("""(0|[1-9]\d{0,4})\.(0|[1-9]\d?)\.(0|[1-9]\d?)""").matchEntire(versionName)
        ?: throw GradleException(
            "appVersionName must be MAJOR.MINOR.PATCH, with MINOR and PATCH from 0 to 99 and no leading zero: '$versionName'",
        )
    val (major, minor, patch) = match.destructured
    val code = major.toInt() * 10_000 + minor.toInt() * 100 + patch.toInt()
    if (code !in 1..2_100_000_000) throw GradleException("versionCode $code of '$versionName' is outside 1..2100000000")
    return code
}

/** The upload key of the Play edition (`docs/ANDROID_RELEASE.md`). Never in git. */
class UploadKey(val storeFile: File, val storePassword: String, val keyAlias: String, val keyPassword: String)

/**
 * Reads the upload key from `android/keystore.properties` (gitignored) or, for each value missing there, from the
 * `CLAIRBOX_UPLOAD_*` environment variables. Null when nothing is set: release builds then stay unsigned (CI).
 * A partial setup fails the build instead of silently producing an unsigned bundle.
 */
fun readUploadKey(): UploadKey? {
    val properties = Properties()
    val propertiesFile = rootProject.layout.projectDirectory.file("keystore.properties")
    providers.fileContents(propertiesFile).asText.orNull?.let { properties.load(it.reader()) }

    fun value(property: String, variable: String): String? =
        properties.getProperty(property)?.trim()?.takeIf { it.isNotEmpty() }
            ?: providers.environmentVariable(variable).orNull?.trim()?.takeIf { it.isNotEmpty() }

    val values = linkedMapOf(
        "storeFile / CLAIRBOX_UPLOAD_STORE_FILE" to value("storeFile", "CLAIRBOX_UPLOAD_STORE_FILE"),
        "storePassword / CLAIRBOX_UPLOAD_STORE_PASSWORD" to value("storePassword", "CLAIRBOX_UPLOAD_STORE_PASSWORD"),
        "keyAlias / CLAIRBOX_UPLOAD_KEY_ALIAS" to value("keyAlias", "CLAIRBOX_UPLOAD_KEY_ALIAS"),
        "keyPassword / CLAIRBOX_UPLOAD_KEY_PASSWORD" to value("keyPassword", "CLAIRBOX_UPLOAD_KEY_PASSWORD"),
    )
    if (values.values.all { it == null }) return null
    val missing = values.filterValues { it == null }.keys
    if (missing.isNotEmpty()) throw GradleException("Upload key incomplete, missing: ${missing.joinToString()}")

    val (storePath, storePassword, keyAlias, keyPassword) = values.values.map { it!! }
    // A relative path is relative to the android/ directory, where keystore.properties lives.
    val storeFile = rootProject.file(storePath)
    if (!storeFile.isFile) throw GradleException("Upload keystore not found: $storeFile")
    return UploadKey(storeFile, storePassword, keyAlias, keyPassword)
}

val uploadKey: UploadKey? = readUploadKey()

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
        versionCode = versionCodeOf(appVersionName)
        versionName = appVersionName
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

    signingConfigs {
        uploadKey?.let { key ->
            create("upload") {
                storeFile = key.storeFile
                storePassword = key.storePassword
                keyAlias = key.keyAlias
                keyPassword = key.keyPassword
            }
        }
    }

    buildTypes {
        getByName("release") {
            // R8: shrinks and optimizes the code, then drops unused resources. Keep rules: proguard-rules.pro.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Signed with the upload key when one is configured; unsigned otherwise (CI), Play App Signing re-signs.
            if (uploadKey != null) {
                signingConfig = signingConfigs.getByName("upload")
            }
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
