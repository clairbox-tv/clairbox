package tv.clairbox.core.recipes

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import tv.clairbox.core.adb.AdbOutputParser
import tv.clairbox.core.adb.AdbShell
import tv.clairbox.core.adb.ShellToken
import tv.clairbox.core.adb.shell
import tv.clairbox.core.catalog.Catalog
import tv.clairbox.core.catalog.CatalogApp
import tv.clairbox.core.catalog.CatalogRecipe
import tv.clairbox.core.catalog.CatalogSafety
import tv.clairbox.core.catalog.CatalogValidator
import tv.clairbox.core.catalog.CheckInternetStep
import tv.clairbox.core.catalog.DisablePackageStep
import tv.clairbox.core.catalog.InstallAppStep
import tv.clairbox.core.catalog.InstallMethod
import tv.clairbox.core.catalog.OpenAppStep
import tv.clairbox.core.catalog.RecipeStep
import tv.clairbox.core.catalog.SetSettingStep
import tv.clairbox.core.devices.DeviceFamily
import tv.clairbox.core.devices.DeviceProfile
import tv.clairbox.core.diagnostics.InternetCheck
import java.io.IOException
import java.time.Clock
import java.util.UUID
import kotlin.time.Duration

/** What happened to one step. */
public enum class StepOutcome {
    /** Changed and recorded in the journal (or, for `open-app` and `check-internet`, done). */
    APPLIED,

    /** Nothing to do (already in the wanted state, or the app is not on this box), or not possible here: see [StepResult.failure]. */
    SKIPPED,

    /** The store page is open on the TV: the user finishes the install with the remote, then the UI confirms. */
    WAITING_FOR_USER,

    FAILED,
}

/** Why a step failed or was skipped, so the UI can show a cause and an action. */
public enum class StepFailure {
    NONE,

    /** A protected package, or an app this box needs (its Home, Settings, TV inputs or a TV input driver). */
    PROTECTED,

    /** A setting outside the allowed list, or an APK install in an edition without [ApkInstaller]. */
    NOT_ALLOWED,

    /** Private DNS is not offered on this box. */
    NOT_SUPPORTED,

    NOT_IN_THIS_STORE,
    NO_STORE_ON_BOX,
    FILE_NOT_VERIFIED,
    DOWNLOAD,

    /** The box refused the command. */
    REFUSED,

    /** The box could not tell which apps open Home, Settings or the TV inputs: nothing is disabled. */
    CANNOT_CHECK,

    /** The box no longer reaches the Internet (after a private DNS change). */
    NO_INTERNET,
}

/** The result of one step; [detail] is a short English text for logs and support, never shown as is. */
public data class StepResult(
    val step: RecipeStep,
    val outcome: StepOutcome,
    val detail: String,
    val failure: StepFailure = StepFailure.NONE,
)

/** The results of [RecipeEngine.apply], which stops at the first failure. */
public data class RecipeReport(val recipeId: String, val steps: List<StepResult>) {
    val succeeded: Boolean get() = steps.none { it.outcome == StepOutcome.FAILED }
}

/** The result of an undo; [failures] are the descriptions of the changes that could not be put back. */
public data class RollbackReport(val undone: Int, val failures: List<String>) {
    val succeeded: Boolean get() = failures.isEmpty()
}

/** Progress of a run, for the UI. Delivered on the caller's coroutine, in order. */
public sealed interface StepEvent {
    /** [step] (number [index] of [total], from 0) is about to be sent. */
    public data class Started(val recipeId: String, val step: RecipeStep, val index: Int, val total: Int) : StepEvent

    /** [result] of the step number [index] of [total]. */
    public data class Finished(val recipeId: String, val result: StepResult, val index: Int, val total: Int) : StepEvent

    /** The changes of [recipeId] were put back (a private DNS that cut the Internet). */
    public data class RecipeUndone(val recipeId: String, val report: RollbackReport) : StepEvent
}

/**
 * Runs catalog recipes on one box (port of the desktop `RecipeEngine`). Every change is journaled, with how to undo
 * it, before it is sent; the journal is what "Undo everything" replays, newest first. Commands are token lists only.
 *
 * Use one engine per [adb] session; steps run one at a time.
 *
 * @param apkInstaller installs `apk` apps; null in the Play edition, where such steps fail as [StepFailure.NOT_ALLOWED].
 * @param internetRetryDelay pause between Internet checks after a private DNS change.
 */
public class RecipeEngine(
    private val adb: AdbShell,
    private val journal: JournalStore,
    private val apkInstaller: ApkInstaller? = null,
    private val clock: Clock = Clock.systemUTC(),
    private val internetRetryDelay: Duration = InternetCheck.DEFAULT_RETRY_DELAY,
) {
    /** Apps that answer Home, the TV inputs and Settings on this box; read once. */
    private var handlers: Set<String>? = null
    private var handlersRead = false

    /** Runs every step of [recipe], stopping at the first failure: the user then chooses to keep or undo. */
    public suspend fun apply(
        device: DeviceProfile,
        deviceId: String,
        catalog: Catalog,
        recipe: CatalogRecipe,
        onEvent: (StepEvent) -> Unit = {},
    ): RecipeReport {
        val results = ArrayList<StepResult>()
        for ((index, step) in recipe.steps.withIndex()) {
            onEvent(StepEvent.Started(recipe.id, step, index, recipe.steps.size))
            val result = applyStep(device, deviceId, catalog, recipe.id, step)
            results += result
            onEvent(StepEvent.Finished(recipe.id, result, index, recipe.steps.size))
            if (result.outcome == StepOutcome.FAILED) break
        }
        return RecipeReport(recipe.id, results)
    }

    /** Runs one step. Used by [tv.clairbox.core.setup.SetupRun], which pauses after a store page is opened. */
    public suspend fun applyStep(
        device: DeviceProfile,
        deviceId: String,
        catalog: Catalog,
        recipeId: String,
        step: RecipeStep,
    ): StepResult {
        currentCoroutineContext().ensureActive()
        return try {
            when (step) {
                is DisablePackageStep -> disable(device, deviceId, recipeId, step)
                is SetSettingStep -> set(device, deviceId, recipeId, step)
                is InstallAppStep -> install(device, deviceId, catalog, recipeId, step)
                is OpenAppStep -> open(catalog, step)
                CheckInternetStep -> checkInternet(step)
            }
        } catch (e: ApkVerificationException) {
            StepResult(step, StepOutcome.FAILED, e.message.orEmpty(), StepFailure.FILE_NOT_VERIFIED)
        } catch (e: IOException) {
            StepResult(step, StepOutcome.FAILED, e.message.orEmpty(), StepFailure.DOWNLOAD)
        }
    }

    /**
     * After a store page was opened: records the app as installed by Clairbox once it is really on the box, so that
     * "Undo everything" can remove it. False while the app is not installed yet. Calling it again changes nothing.
     */
    public suspend fun confirmStoreInstall(device: DeviceProfile, deviceId: String, recipeId: String, app: CatalogApp): Boolean {
        if (!isInstalled(app.packageName)) return false
        val known = journal.read(deviceId).any { entry ->
            val undo = entry.undo
            undo is UninstallPackageUndo && undo.packageName == app.packageName && entry.status == JournalStatus.DONE
        }
        if (!known) {
            record(deviceId, newId(), recipeId, "Installed ${app.name} from the store", UninstallPackageUndo(app.packageName), JournalStatus.DONE)
        }
        return true
    }

    /** Undoes every change still in effect on this box ([activeChanges]), newest first. */
    public suspend fun rollback(deviceId: String): RollbackReport = undo(deviceId, activeChanges(deviceId))

    /** Undoes the changes of one recipe only (for example a private DNS whose Internet check failed), newest first. */
    public suspend fun undoRecipe(deviceId: String, recipeId: String): RollbackReport =
        undo(deviceId, activeChanges(deviceId).filter { it.recipeId == recipeId })

    /** Changes of this box that "Undo everything" would put back, oldest first. */
    public suspend fun activeChanges(deviceId: String): List<JournalEntry> = journal.read(deviceId).filter { it.isActive }

    private suspend fun undo(deviceId: String, entries: List<JournalEntry>): RollbackReport {
        val failures = ArrayList<String>()
        var undone = 0
        for (entry in entries.asReversed()) {
            currentCoroutineContext().ensureActive()
            if (revert(entry.undo)) {
                journal.append(deviceId, entry.copy(time = clock.instant(), status = JournalStatus.UNDONE))
                undone++
            } else {
                failures += entry.description
            }
        }
        return RollbackReport(undone, failures)
    }

    private suspend fun disable(device: DeviceProfile, deviceId: String, recipeId: String, step: DisablePackageStep): StepResult {
        val pkg = step.packageName
        // Checked again here: the catalog was validated, but this line must hold whatever produced the step.
        if (!CatalogValidator.isPackageName(pkg) || CatalogSafety.isProtected(pkg)) {
            return StepResult(step, StepOutcome.FAILED, "$pkg is protected.", StepFailure.PROTECTED)
        }
        if (!isInstalled(pkg)) return StepResult(step, StepOutcome.SKIPPED, "$pkg is not on this box.")

        val guard = guard(device, pkg)
        if (guard != StepFailure.NONE) return StepResult(step, StepOutcome.SKIPPED, "$pkg is needed by this box.", guard)

        val disabled = adb.shell(shell("pm", "list", "packages", "-d", pkg))
        if (pkg in AdbOutputParser.parsePackages(disabled.output)) {
            return StepResult(step, StepOutcome.SKIPPED, "$pkg is already disabled.")
        }

        val id = newId()
        val description = "Disabled $pkg"
        val undo = EnablePackageUndo(pkg)
        record(deviceId, id, recipeId, description, undo, JournalStatus.PENDING)
        val result = adb.shell(shell("pm", "disable-user", "--user", "0", pkg))
        val ok = result.succeeded && "disabled-user" in result.output
        record(deviceId, id, recipeId, description, undo, if (ok) JournalStatus.DONE else JournalStatus.FAILED)
        return if (ok) {
            StepResult(step, StepOutcome.APPLIED, description)
        } else {
            StepResult(step, StepOutcome.FAILED, result.output, StepFailure.REFUSED)
        }
    }

    private suspend fun set(device: DeviceProfile, deviceId: String, recipeId: String, step: SetSettingStep): StepResult {
        if (!CatalogSafety.isAllowedSetting(step.namespace, step.key) || !ShellToken.isSafe(step.value)) {
            return StepResult(step, StepOutcome.FAILED, "${step.namespace}/${step.key} is not allowed.", StepFailure.NOT_ALLOWED)
        }
        if (step.key.startsWith("private_dns") && !device.supportsPrivateDns) {
            return StepResult(step, StepOutcome.SKIPPED, "Private DNS is not supported on this box.", StepFailure.NOT_SUPPORTED)
        }

        val previous = readSetting(step.namespace, step.key)
        if (previous == step.value) return StepResult(step, StepOutcome.SKIPPED, "${step.key} is already ${step.value}.")
        if (previous != null && !ShellToken.isSafe(previous)) {
            // The old value could not be written back safely: do not change it.
            return StepResult(step, StepOutcome.FAILED, "${step.key} has a value Clairbox cannot restore.")
        }

        val id = newId()
        val undo = RestoreSettingUndo(step.namespace, step.key, previous)
        val description = "Set ${step.key} to ${step.value}"
        record(deviceId, id, recipeId, description, undo, JournalStatus.PENDING)
        adb.shell(shell("settings", "put", step.namespace, step.key, step.value))
        val ok = readSetting(step.namespace, step.key) == step.value
        record(deviceId, id, recipeId, description, undo, if (ok) JournalStatus.DONE else JournalStatus.FAILED)
        return if (ok) {
            StepResult(step, StepOutcome.APPLIED, description)
        } else {
            StepResult(step, StepOutcome.FAILED, description, StepFailure.REFUSED)
        }
    }

    private suspend fun install(
        device: DeviceProfile,
        deviceId: String,
        catalog: Catalog,
        recipeId: String,
        step: InstallAppStep,
    ): StepResult {
        val app = catalog.findApp(step.appId)
            ?: return StepResult(step, StepOutcome.FAILED, "Unknown app ${step.appId}.")
        if (isInstalled(app.packageName)) return StepResult(step, StepOutcome.SKIPPED, "${app.name} is already installed.")

        if (app.install.method == InstallMethod.STORE) return openStorePage(device, step, app)

        val installer = apkInstaller
            ?: return StepResult(step, StepOutcome.FAILED, "${app.name} cannot be installed in this edition.", StepFailure.NOT_ALLOWED)
        val apk = installer.fetch(app)
        val id = newId()
        val description = "Installed ${app.name}"
        val undo = UninstallPackageUndo(app.packageName)
        record(deviceId, id, recipeId, description, undo, JournalStatus.PENDING)
        val result = installer.install(adb, apk)
        val installed = result.succeeded && isInstalled(app.packageName)
        record(deviceId, id, recipeId, description, undo, if (installed) JournalStatus.DONE else JournalStatus.FAILED)
        return if (installed) {
            StepResult(step, StepOutcome.APPLIED, description)
        } else {
            StepResult(step, StepOutcome.FAILED, result.output, StepFailure.REFUSED)
        }
    }

    /** Opens the app's page in the box's own store; nothing is installed without the user. */
    private suspend fun openStorePage(device: DeviceProfile, step: InstallAppStep, app: CatalogApp): StepResult {
        when (StoreAvailability.of(app, device)) {
            Availability.NOT_IN_THIS_STORE ->
                return StepResult(step, StepOutcome.SKIPPED, "${app.name} is not in this box's store.", StepFailure.NOT_IN_THIS_STORE)
            Availability.NO_STORE_ON_BOX ->
                return StepResult(step, StepOutcome.SKIPPED, "This box has no Google Play Store.", StepFailure.NO_STORE_ON_BOX)
            Availability.AVAILABLE -> Unit
        }

        val uri = if (device.family == DeviceFamily.FIRE_OS) {
            "amzn://apps/android?p=${app.packageName}"
        } else {
            "market://details?id=${app.packageName}"
        }
        val opened = adb.shell(shell("am", "start", "-a", "android.intent.action.VIEW", "-d", uri))
        if ("unable to resolve Intent" in opened.output) {
            // No store app answers on this box (uncertified boxes, emulators without Google Play).
            return StepResult(step, StepOutcome.SKIPPED, "This box has no store that can open the app page.", StepFailure.NO_STORE_ON_BOX)
        }
        val ok = opened.succeeded && "Error" !in opened.output
        return if (ok) {
            StepResult(step, StepOutcome.WAITING_FOR_USER, app.name)
        } else {
            StepResult(step, StepOutcome.FAILED, opened.output, StepFailure.REFUSED)
        }
    }

    /**
     * Opens an installed app on the TV with its launcher entry (`monkey -p <package> -c LEANBACK_LAUNCHER 1`, then the
     * phone launcher category). The app then guides the user, for example to make itself the home screen: Clairbox
     * turns on no accessibility service itself and never stops an app (a force-stop on a launcher removes its
     * accessibility service on Android 9). Nothing changes on the box, so nothing is journaled nor undone.
     */
    private suspend fun open(catalog: Catalog, step: OpenAppStep): StepResult {
        val app = catalog.findApp(step.appId)
        if (app == null || !CatalogValidator.isPackageName(app.packageName)) {
            return StepResult(step, StepOutcome.FAILED, "Unknown app ${step.appId}.")
        }
        // Not installed (the user passed on it): nothing to open, the run goes on.
        if (!isInstalled(app.packageName)) return StepResult(step, StepOutcome.SKIPPED, "${app.name} is not on this box.")

        var output = ""
        for (category in LAUNCH_CATEGORIES) {
            val result = adb.shell(shell("monkey", "-p", app.packageName, "-c", category, "1"))
            output = result.output
            if (result.succeeded &&
                "No activities found" !in output &&
                "monkey aborted" !in output &&
                "Error" !in output
            ) {
                return StepResult(step, StepOutcome.APPLIED, "Opened ${app.name} on the TV")
            }
        }
        // Not fatal: the app is installed, and the user can open it from the TV's own app list.
        return StepResult(step, StepOutcome.SKIPPED, output.trim(), StepFailure.REFUSED)
    }

    /**
     * Box-specific guards, ported from CleanYourTV's disable.sh (MIT): never disable the app that opens Home, the TV
     * inputs or Settings on this box, nor a TV input driver. When the box cannot answer, nothing is disabled.
     */
    private suspend fun guard(device: DeviceProfile, pkg: String): StepFailure {
        if (pkg == device.currentLauncherPackage) return StepFailure.PROTECTED

        if (!handlersRead) {
            handlers = readHandlers()
            handlersRead = true
        }
        val known = handlers ?: return StepFailure.CANNOT_CHECK
        if (pkg in known) return StepFailure.PROTECTED

        val text = adb.shell(shell("dumpsys", "package", pkg)).output
        if ("Package [$pkg]" !in text) return StepFailure.CANNOT_CHECK
        return if ("android.permission.TV_INPUT_HARDWARE" in text || "android.media.tv.TvInputService" in text) {
            StepFailure.PROTECTED
        } else {
            StepFailure.NONE
        }
    }

    /** Apps that answer Home, the TV input channels and Settings; null when the box does not say. */
    private suspend fun readHandlers(): Set<String>? {
        val home = adb.shell(
            shell("cmd", "package", "query-activities", "--brief", "-a", "android.intent.action.MAIN", "-c", "android.intent.category.HOME"),
        )
        val inputs = adb.shell(
            shell("cmd", "package", "query-activities", "--brief", "-a", "android.intent.action.VIEW", "-t", "vnd.android.cursor.item/channel"),
        )
        val settings = adb.shell(shell("cmd", "package", "query-activities", "--brief", "-a", "android.settings.SETTINGS"))
        val settingsApps = parseHandlers(settings.output)
        val homeApps = parseHandlers(home.output)
        if (settingsApps.isEmpty() || homeApps.isEmpty()) return null
        return settingsApps + homeApps + parseHandlers(inputs.output)
    }

    private suspend fun checkInternet(step: RecipeStep): StepResult =
        if (InternetCheck.run(adb, internetRetryDelay)) {
            StepResult(step, StepOutcome.APPLIED, "Internet OK")
        } else {
            StepResult(step, StepOutcome.FAILED, "No Internet", StepFailure.NO_INTERNET)
        }

    private suspend fun revert(undo: UndoAction): Boolean = when (undo) {
        is EnablePackageUndo ->
            CatalogValidator.isPackageName(undo.packageName) &&
                adb.shell(shell("pm", "enable", undo.packageName)).succeeded
        is RestoreSettingUndo -> restore(undo)
        is UninstallPackageUndo -> uninstall(undo)
    }

    private suspend fun restore(undo: RestoreSettingUndo): Boolean {
        if (!CatalogSafety.isAllowedSetting(undo.namespace, undo.key)) return false
        val previous = undo.previousValue
        when {
            previous == null -> adb.shell(shell("settings", "delete", undo.namespace, undo.key))
            ShellToken.isSafe(previous) -> adb.shell(shell("settings", "put", undo.namespace, undo.key, previous))
            else -> return false
        }
        return readSetting(undo.namespace, undo.key) == previous
    }

    private suspend fun uninstall(undo: UninstallPackageUndo): Boolean {
        if (!CatalogValidator.isPackageName(undo.packageName)) return false
        if (!isInstalled(undo.packageName)) return true
        val result = adb.shell(shell("pm", "uninstall", undo.packageName))
        return result.succeeded && "Success" in result.output
    }

    private suspend fun isInstalled(pkg: String): Boolean = "package:" in adb.shell(shell("pm", "path", pkg)).output

    /** Reads a setting; null when it does not exist (Android prints "null"). */
    private suspend fun readSetting(namespace: String, key: String): String? {
        val value = adb.shell(shell("settings", "get", namespace, key)).output.trim()
        return if (value.isEmpty() || value == "null") null else value
    }

    private suspend fun record(deviceId: String, id: String, recipeId: String, description: String, undo: UndoAction, status: JournalStatus) {
        journal.append(deviceId, JournalEntry(id, clock.instant(), recipeId, description, undo, status))
    }

    internal companion object {
        private val LAUNCH_CATEGORIES = listOf("android.intent.category.LEANBACK_LAUNCHER", "android.intent.category.LAUNCHER")

        private val HANDLER_LINE = Regex("""^\s*([A-Za-z_][A-Za-z0-9_]*(?:\.[A-Za-z0-9_]+)+)/""")

        /** Package names of `query-activities --brief` output (lines "package/activity"). */
        fun parseHandlers(output: String): Set<String> =
            output.replace("\r", "").split('\n').mapNotNullTo(LinkedHashSet()) { HANDLER_LINE.find(it)?.groupValues?.get(1) }

        private fun newId(): String = UUID.randomUUID().toString().replace("-", "")
    }
}
