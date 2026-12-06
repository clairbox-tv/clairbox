package tv.clairbox.core.testing

import tv.clairbox.core.adb.AdbShell
import tv.clairbox.core.adb.ShellResult
import tv.clairbox.core.catalog.Catalog
import tv.clairbox.core.catalog.CatalogApp
import tv.clairbox.core.recipes.ApkInstaller
import tv.clairbox.core.recipes.ApkVerificationException
import tv.clairbox.core.recipes.VerifiedApk
import tv.clairbox.core.security.PortProbe
import java.io.File
import java.time.Instant
import kotlin.time.Duration

/** Installs the APK on the [FakeBox] when its package is in [installable]; fails verification when [fail]. */
class FakeApkInstaller(private val box: FakeBox) : ApkInstaller {
    var fail = false
    val installable = HashSet<String>()
    val fetched = ArrayList<String>()

    override suspend fun fetch(app: CatalogApp): VerifiedApk {
        if (fail) throw ApkVerificationException("hash mismatch")
        fetched += app.id
        return VerifiedApk(app, File("/cache/${app.id}.apk"))
    }

    override suspend fun install(adb: AdbShell, apk: VerifiedApk): ShellResult {
        box.events += "install ${apk.file.name}"
        return if (apk.app.packageName in installable) {
            box.installed += apk.app.packageName
            ShellResult(0, "Success")
        } else {
            ShellResult(1, "Failure [INSTALL_FAILED_INVALID_APK]")
        }
    }
}

/** (host, port, call number from 1) → open. */
class FakePortProbe(private val isOpen: (String, Int, Int) -> Boolean) : PortProbe {
    var calls = 0
        private set

    override suspend fun isOpen(host: String, port: Int, timeout: Duration): Boolean = isOpen(host, port, ++calls)
}

/** A catalog with these apps and no recipes. */
fun catalogOf(vararg apps: CatalogApp): Catalog =
    Catalog(1, 1, Instant.parse("2027-01-01T00:00:00Z"), apps.toList(), emptyList())
