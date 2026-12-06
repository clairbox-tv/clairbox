package tv.clairbox.core.recipes

import tv.clairbox.core.adb.AdbShell
import tv.clairbox.core.adb.ShellResult
import tv.clairbox.core.catalog.CatalogApp
import java.io.File

/** An APK downloaded from [app]'s official URL whose size and SHA-256 matched the catalog's pin. */
public data class VerifiedApk(val app: CatalogApp, val file: File)

/** The downloaded file does not match the size or SHA-256 pinned by the signed catalog. Nothing is installed. */
public class ApkVerificationException(message: String) : Exception(message)

/**
 * Installs catalog apps of the `apk` method ([tv.clairbox.core.catalog.InstallMethod.APK]). Full edition only: the
 * Play edition passes no installer to [RecipeEngine], which then refuses such steps.
 *
 * The real implementation belongs to the app (it streams the file with `exec:cmd package install -S <size>`); the
 * engine only sees this interface.
 */
public interface ApkInstaller {
    /**
     * Downloads the APK from `app.install.url` and checks its size and SHA-256 against the catalog.
     *
     * @throws ApkVerificationException the file does not match its pin.
     * @throws java.io.IOException the download failed.
     */
    public suspend fun fetch(app: CatalogApp): VerifiedApk

    /** Sends [apk] to the box and installs it. Succeeds when the box answers `Success`. */
    public suspend fun install(adb: AdbShell, apk: VerifiedApk): ShellResult
}
