package tv.clairbox.android.screenshots

import androidx.compose.runtime.Composable
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.NightMode
import com.android.resources.ScreenRatio
import org.junit.Rule
import org.junit.Test
import tv.clairbox.android.ApplyPhase
import tv.clairbox.android.ApplyState
import tv.clairbox.android.BoxInfo
import tv.clairbox.android.Choices
import tv.clairbox.android.ClairboxActions
import tv.clairbox.android.CloseState
import tv.clairbox.android.ClosePhase
import tv.clairbox.android.ConnectState
import tv.clairbox.android.DeviceKind
import tv.clairbox.android.FoundBox
import tv.clairbox.android.HistoryEntry
import tv.clairbox.android.RowStatus
import tv.clairbox.android.RunRow
import tv.clairbox.android.ScanState
import tv.clairbox.android.ScanStatus
import tv.clairbox.android.Screen
import tv.clairbox.android.UiState
import tv.clairbox.android.connect.AdbBoxConnector
import tv.clairbox.android.connect.ConnectAction
import tv.clairbox.android.scan.BoxAddress
import tv.clairbox.android.setup.BoxOptions
import tv.clairbox.android.setup.PlanItem
import tv.clairbox.android.setup.PlanItems
import tv.clairbox.android.ui.screens.ApplyScreen
import tv.clairbox.android.ui.screens.BoxScreen
import tv.clairbox.android.ui.screens.CloseScreen
import tv.clairbox.android.ui.screens.ConnectScreen
import tv.clairbox.android.ui.screens.FindScreen
import tv.clairbox.android.ui.screens.WelcomeScreen
import tv.clairbox.android.ui.theme.ClairboxTheme
import tv.clairbox.core.catalog.Catalog
import tv.clairbox.core.catalog.CatalogEdition
import tv.clairbox.core.catalog.CatalogVersionStore
import tv.clairbox.core.catalog.InMemoryCatalogVersionStorage
import tv.clairbox.core.catalog.OfficialCatalog
import tv.clairbox.core.catalog.forEdition
import tv.clairbox.core.devices.DeviceFamily
import tv.clairbox.core.devices.DeviceProfile
import tv.clairbox.core.security.CloseOutcome
import tv.clairbox.core.security.CloseReport
import tv.clairbox.core.setup.SetupChoices
import tv.clairbox.core.setup.SetupPlanner
import java.io.File
import java.time.Instant

/**
 * The Google Play phone screenshots: the real screens, drawn by Paparazzi with fixed states, in the dark theme, at
 * 1080 x 1920 px (a 420 dpi phone). Not part of the usual unit tests: see `app/build.gradle.kts`.
 *
 * Record them with `./gradlew :app:recordPaparazziPlayDebug --tests 'tv.clairbox.android.screenshots.*'`; the PNG files
 * are written under `app/src/test/snapshots/images/`, one per screen and language.
 *
 * The box choices come from the signed catalog of the repository (Play edition), as in the app. The box itself is
 * made up: a Google TV box whose codename has a tested list.
 */
abstract class StoreScreenshots(language: String) {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_8.copy(
            // 16:9, the ratio Google Play shows best (the Pixel 8's 20:9 is over the 2:1 limit of the store).
            screenHeight = 1920,
            screenWidth = 1080,
            ratio = ScreenRatio.NOTLONG,
            nightMode = NightMode.NIGHT,
            locale = language,
        ),
        showSystemUi = false,
        useDeviceResolution = true,
    )

    @Test
    fun shot1Welcome() = shot {
        WelcomeScreen(onAccept = {})
    }

    @Test
    fun shot2FindTheBox() = shot {
        val state = UiState(
            screen = Screen.FIND,
            kind = DeviceKind.GOOGLE_TV,
            scan = ScanState(
                status = ScanStatus.DONE,
                done = 254,
                total = 254,
                found = listOf(FoundBox(BOX, BOX_NAME), FoundBox(BoxAddress("192.168.1.34"), name = null)),
                network = "192.168.1.0/24",
            ),
        )
        FindScreen(state, NoActions)
    }

    @Test
    fun shot3AcceptOnTheTv() = shot {
        val total = AdbBoxConnector.APPROVAL_SECONDS
        val state = UiState(
            screen = Screen.CONNECT,
            target = BOX,
            connect = ConnectState.WaitingForApproval(secondsLeft = (total * 3 / 4).coerceAtLeast(1), totalSeconds = total),
        )
        ConnectScreen(state, NoActions)
    }

    @Test
    fun shot4YourBox() = shot {
        val options = BoxOptions.build(catalog, PROFILE, apkInstallsAvailable = false)
        val state = connected(Screen.BOX).copy(
            options = options,
            choices = Choices(
                lighten = options.hasModelList,
                dnsRecipeId = options.dns.firstOrNull { it.isAvailable }?.recipeId,
                appRecipeIds = setOfNotNull(options.apps.firstOrNull { it.isAvailable }?.recipeId),
            ),
        )
        BoxScreen(state, NoActions)
    }

    @Test
    fun shot5Apply() = shot {
        val options = BoxOptions.build(catalog, PROFILE, apkInstallsAvailable = false)
        val plan = SetupPlanner.plan(
            catalog,
            PROFILE,
            SetupChoices(
                recipes = listOfNotNull(options.apps.firstOrNull { it.isAvailable }?.recipeId),
                modelList = options.hasModelList,
                dnsRecipe = options.dns.firstOrNull { it.isAvailable }?.recipeId,
            ),
        )
        val grouped = PlanItems.group(plan)
        // The first two lines are done, the third is running, the others wait.
        val rows = grouped.items.mapIndexed { line, item ->
            val row = RunRow(item, grouped.stepsPerLine[line])
            when {
                line < 2 -> done(row)
                line == 2 -> row.copy(status = RowStatus.RUNNING)
                else -> row
            }
        }
        val state = connected(Screen.APPLY).copy(plan = plan, grouped = grouped, apply = ApplyState(rows, ApplyPhase.RUNNING))
        ApplyScreen(state, NoActions)
    }

    @Test
    fun shot6AccessClosed() = shot {
        val state = connected(Screen.CLOSE).copy(
            apply = ApplyState(rows = emptyList(), phase = ApplyPhase.FINISHED),
            close = CloseState(phase = ClosePhase.DONE, report = CloseReport(CloseOutcome.CLOSED, openPorts = emptyList())),
        )
        CloseScreen(state, NoActions)
    }

    private fun shot(content: @Composable () -> Unit) {
        paparazzi.snapshot {
            ClairboxTheme(darkTheme = true) { content() }
        }
    }

    private fun connected(screen: Screen) = UiState(
        screen = screen,
        edition = CatalogEdition.PLAY,
        catalog = catalog,
        catalogVersion = catalog.version,
        kind = DeviceKind.GOOGLE_TV,
        target = BOX,
        box = BoxInfo(BOX, PROFILE, deviceId = "store-screenshots"),
    )

    /** A finished line, as the progress screen shows it (a turn-off line with two apps not on this box). */
    private fun done(row: RunRow): RunRow = when (row.item) {
        is PlanItem.TurnOff -> {
            val skipped = minOf(2, row.steps)
            row.copy(status = RowStatus.APPLIED, applied = row.steps - skipped, skipped = skipped, finished = row.steps)
        }
        is PlanItem.StoreInstall -> row.copy(status = RowStatus.APPLIED, applied = row.steps, finished = row.steps, installed = true)
        else -> row.copy(status = RowStatus.APPLIED, applied = row.steps, finished = row.steps)
    }

    private companion object {
        val BOX = BoxAddress("192.168.1.20")
        const val BOX_NAME = "TV Box 4K"

        /** A made-up Google TV box; its codename `twilight` has a tested list in the catalog. */
        val PROFILE = DeviceProfile(
            serial = BOX.serial,
            manufacturer = "",
            model = BOX_NAME,
            androidVersion = "14",
            sdkLevel = 34,
            family = DeviceFamily.GOOGLE_TV,
            fireOsVersion = null,
            freeStorageBytes = 5_400_000_000L,
            currentLauncher = null,
            suspicions = emptySet(),
            device = "twilight",
        )

        /** The repository's signed catalog, checked as the app does, at a fixed date so that the images never drift. */
        val catalog: Catalog by lazy {
            val dir = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
                .map { File(it, "catalog") }
                .first { File(it, "catalog.json").isFile }
            OfficialCatalog.load(
                catalogBytes = File(dir, "catalog.json").readBytes(),
                signature = File(dir, "catalog.json.minisig").readText(),
                versions = CatalogVersionStore(InMemoryCatalogVersionStorage()),
                now = Instant.parse("2026-12-01T00:00:00Z"),
            ).catalog.forEdition(CatalogEdition.PLAY)
        }
    }
}

class EnglishStoreScreenshots : StoreScreenshots("en")

class FrenchStoreScreenshots : StoreScreenshots("fr")

/** The screens' callbacks, unused: nothing is pressed in a screenshot. */
private object NoActions : ClairboxActions {
    override fun acceptWelcome() = Unit
    override fun closePendingBoxes() = Unit
    override fun leavePending() = Unit
    override fun chooseKind(kind: DeviceKind) = Unit
    override fun boxIsReady() = Unit
    override fun startScan() = Unit
    override fun cancelScan() = Unit
    override fun updateManualAddress(text: String) = Unit
    override fun connectManual() = Unit
    override fun connectTo(address: BoxAddress) = Unit
    override fun onConnectAction(action: ConnectAction) = Unit
    override fun cancelConnect() = Unit
    override fun openPairing() = Unit
    override fun updatePairingAddress(text: String) = Unit
    override fun updatePairingCode(text: String) = Unit
    override fun updateConnectionAddress(text: String) = Unit
    override fun pairAndConnect() = Unit
    override fun cancelPairing() = Unit
    override fun setLighten(on: Boolean) = Unit
    override fun chooseHome(recipeId: String?) = Unit
    override fun chooseDns(recipeId: String?) = Unit
    override fun updateCustomDns(text: String) = Unit
    override fun toggleApp(recipeId: String) = Unit
    override fun review() = Unit
    override fun startSetup() = Unit
    override fun confirmStoreInstall() = Unit
    override fun skipStoreInstall() = Unit
    override fun undoAfterStop() = Unit
    override fun undoEverything() = Unit
    override fun goToClose() = Unit
    override fun setTurnOffDebugging(on: Boolean) = Unit
    override fun closeAccess() = Unit
    override fun checkAgain() = Unit
    override fun finishSession() = Unit
    override fun openHistory() = Unit
    override fun undoBox(entry: HistoryEntry) = Unit
    override fun openAbout() = Unit
    override fun requestLeave() = Unit
    override fun dismissLeave() = Unit
    override fun back() = Unit
}
