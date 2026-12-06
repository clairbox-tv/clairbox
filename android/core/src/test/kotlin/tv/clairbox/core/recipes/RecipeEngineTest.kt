package tv.clairbox.core.recipes

import kotlinx.coroutines.test.runTest
import tv.clairbox.core.catalog.AppInstall
import tv.clairbox.core.catalog.AppStore
import tv.clairbox.core.catalog.CatalogApp
import tv.clairbox.core.catalog.CatalogRecipe
import tv.clairbox.core.catalog.CheckInternetStep
import tv.clairbox.core.catalog.DisablePackageStep
import tv.clairbox.core.catalog.InstallAppStep
import tv.clairbox.core.catalog.InstallMethod
import tv.clairbox.core.catalog.LocalizedText
import tv.clairbox.core.catalog.OpenAppStep
import tv.clairbox.core.catalog.RealCatalog
import tv.clairbox.core.catalog.RecipeStep
import tv.clairbox.core.catalog.SetSettingStep
import tv.clairbox.core.devices.DeviceFamily
import tv.clairbox.core.devices.DeviceProfile
import tv.clairbox.core.testing.FakeApkInstaller
import tv.clairbox.core.testing.FakeBox
import tv.clairbox.core.testing.catalogOf
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration

class RecipeEngineTest {
    private val box = FakeBox()
    private val journal = MemoryJournalStore()
    private val apks = FakeApkInstaller(box)
    private val engine = RecipeEngine(box, journal, apks, internetRetryDelay = Duration.ZERO)

    private fun profile(family: DeviceFamily = DeviceFamily.GOOGLE_TV, sdk: Int = 31, model: String = "Chromecast") =
        DeviceProfile(
            "192.168.1.20:5555", "Google", model, "12", sdk, family, null, null,
            "com.google.android.tvlauncher", emptySet(),
        )

    private fun recipe(vararg steps: RecipeStep) = CatalogRecipe("test", TEXT, TEXT, steps.toList())

    private suspend fun disable(pkg: String): StepResult {
        box.installed += pkg
        return engine.applyStep(profile(), DEVICE, catalogOf(), "r", DisablePackageStep(pkg))
    }

    @Test
    fun `disable is journaled and undone`() = runTest {
        box.installed += "com.example.ads"

        val report = engine.apply(profile(), DEVICE, catalogOf(), recipe(DisablePackageStep("com.example.ads")))

        assertTrue(report.succeeded)
        assertEquals(StepOutcome.APPLIED, report.steps[0].outcome)
        assertTrue("com.example.ads" in box.disabled)
        assertEquals(
            listOf(
                listOf("pm", "path", "com.example.ads"),
                listOf("cmd", "package", "query-activities", "--brief", "-a", "android.intent.action.MAIN", "-c", "android.intent.category.HOME"),
                listOf("cmd", "package", "query-activities", "--brief", "-a", "android.intent.action.VIEW", "-t", "vnd.android.cursor.item/channel"),
                listOf("cmd", "package", "query-activities", "--brief", "-a", "android.settings.SETTINGS"),
                listOf("dumpsys", "package", "com.example.ads"),
                listOf("pm", "list", "packages", "-d", "com.example.ads"),
                listOf("pm", "disable-user", "--user", "0", "com.example.ads"),
            ),
            box.commands,
        )
        val entry = journal.read(DEVICE).single()
        assertEquals(JournalStatus.DONE, entry.status)
        assertEquals(EnablePackageUndo("com.example.ads"), entry.undo)
        box.commands.clear()

        val rollback = engine.rollback(DEVICE)

        assertTrue(rollback.succeeded)
        assertEquals(1, rollback.undone)
        assertFalse("com.example.ads" in box.disabled)
        assertEquals(listOf(listOf("pm", "enable", "com.example.ads")), box.commands)
        assertEquals(emptyList(), engine.activeChanges(DEVICE))
    }

    @Test
    fun `the journal holds a pending line before the command is sent`() = runTest {
        // Raw lines: pending (written before the command), then done.
        val store = MemoryJournalStore()
        val spy = object : JournalStore by store {
            val statuses = ArrayList<JournalStatus>()
            override suspend fun append(deviceId: String, entry: JournalEntry) {
                statuses += entry.status
                if (entry.status == JournalStatus.PENDING) {
                    assertFalse(box.commandLines.any { it.startsWith("pm disable-user --user 0 com.example.other") })
                }
                store.append(deviceId, entry)
            }
        }
        box.installed += "com.example.other"
        RecipeEngine(box, spy).apply(profile(), DEVICE, catalogOf(), recipe(DisablePackageStep("com.example.other")))
        assertEquals(listOf(JournalStatus.PENDING, JournalStatus.DONE), spy.statuses)
    }

    @Test
    fun `protected package is never disabled`() = runTest {
        box.installed += "com.android.vending"

        val report = engine.apply(profile(), DEVICE, catalogOf(), recipe(DisablePackageStep("com.android.vending")))

        assertFalse(report.succeeded)
        assertEquals(StepFailure.PROTECTED, report.steps[0].failure)
        assertEquals(emptySet(), box.disabled)
        assertEquals(emptyList(), box.commands)
        assertEquals(emptyList(), journal.read(DEVICE))
    }

    @Test
    fun `invalid package name is refused before anything is sent`() = runTest {
        val report = engine.apply(profile(), DEVICE, catalogOf(), recipe(DisablePackageStep("com.example;reboot")))

        assertEquals(StepFailure.PROTECTED, report.steps[0].failure)
        assertEquals(emptyList(), box.commands)
    }

    @Test
    fun `missing or already disabled packages are skipped`() = runTest {
        box.installed += "com.example.off"
        box.disabled += "com.example.off"

        val report = engine.apply(
            profile(), DEVICE, catalogOf(),
            recipe(DisablePackageStep("com.example.absent"), DisablePackageStep("com.example.off")),
        )

        assertTrue(report.steps.all { it.outcome == StepOutcome.SKIPPED })
        assertEquals(emptyList(), journal.read(DEVICE))
    }

    @Test
    fun `apps that open Home, inputs or Settings are never disabled`() = runTest {
        box.homeApps += "com.vendor.home"
        box.inputApps += "com.vendor.inputs"
        box.settingsApps += "com.vendor.settings"

        for (pkg in listOf("com.vendor.home", "com.vendor.inputs", "com.vendor.settings")) {
            val result = disable(pkg)
            assertEquals(StepOutcome.SKIPPED, result.outcome)
            assertEquals(StepFailure.PROTECTED, result.failure)
        }
        assertEquals(emptySet(), box.disabled)
        // The handlers are read once per session.
        assertEquals(1, box.commandLines.count { it.endsWith("android.settings.SETTINGS") })
    }

    @Test
    fun `current launcher and TV input drivers are never disabled`() = runTest {
        box.tvInputDrivers += "com.vendor.hdmi"

        assertEquals(StepFailure.PROTECTED, disable("com.vendor.hdmi").failure)
        assertEquals(StepFailure.PROTECTED, disable("com.google.android.tvlauncher").failure)
        assertEquals(emptySet(), box.disabled)
    }

    @Test
    fun `nothing is disabled when the box cannot say what it needs`() = runTest {
        box.settingsApps.clear()

        val result = disable("com.vendor.ads")

        assertEquals(StepFailure.CANNOT_CHECK, result.failure)
        assertEquals(emptySet(), box.disabled)
    }

    @Test
    fun `setting restores its previous value or deletes it`() = runTest {
        box.settings["global/private_dns_mode"] = "opportunistic"
        val recipe = recipe(
            SetSettingStep("global", "private_dns_mode", "hostname"),
            SetSettingStep("global", "private_dns_specifier", "dns.adguard-dns.com"),
        )

        val report = engine.apply(profile(), DEVICE, catalogOf(), recipe)

        assertTrue(report.succeeded)
        assertEquals("hostname", box.settings["global/private_dns_mode"])
        assertEquals("dns.adguard-dns.com", box.settings["global/private_dns_specifier"])
        assertEquals(
            listOf(
                listOf("settings", "get", "global", "private_dns_mode"),
                listOf("settings", "put", "global", "private_dns_mode", "hostname"),
                listOf("settings", "get", "global", "private_dns_mode"),
                listOf("settings", "get", "global", "private_dns_specifier"),
                listOf("settings", "put", "global", "private_dns_specifier", "dns.adguard-dns.com"),
                listOf("settings", "get", "global", "private_dns_specifier"),
            ),
            box.commands,
        )
        assertEquals(
            listOf(
                RestoreSettingUndo("global", "private_dns_mode", "opportunistic"),
                RestoreSettingUndo("global", "private_dns_specifier", null),
            ),
            engine.activeChanges(DEVICE).map { it.undo },
        )
        box.commands.clear()

        engine.rollback(DEVICE)

        assertEquals("opportunistic", box.settings["global/private_dns_mode"])
        assertFalse("global/private_dns_specifier" in box.settings)
        assertEquals(
            listOf(
                listOf("settings", "delete", "global", "private_dns_specifier"),
                listOf("settings", "get", "global", "private_dns_specifier"),
                listOf("settings", "put", "global", "private_dns_mode", "opportunistic"),
                listOf("settings", "get", "global", "private_dns_mode"),
            ),
            box.commands,
        )
    }

    @Test
    fun `setting outside the list is refused`() = runTest {
        val report = engine.apply(profile(), DEVICE, catalogOf(), recipe(SetSettingStep("global", "adb_enabled", "1")))

        assertFalse(report.succeeded)
        assertEquals(StepFailure.NOT_ALLOWED, report.steps[0].failure)
        assertEquals(emptyList(), box.commands)
    }

    @Test
    fun `setting with an unsafe old value is left alone`() = runTest {
        box.settings["global/private_dns_specifier"] = "a b"

        val report = engine.apply(profile(), DEVICE, catalogOf(), recipe(SetSettingStep("global", "private_dns_specifier", "dns.quad9.net")))

        assertFalse(report.succeeded)
        assertEquals("a b", box.settings["global/private_dns_specifier"])
        assertEquals(emptyList(), journal.read(DEVICE))
    }

    @Test
    fun `private DNS is skipped on Fire OS`() = runTest {
        val report = engine.apply(
            profile(DeviceFamily.FIRE_OS, 28, "AFTKA"), DEVICE, catalogOf(),
            recipe(SetSettingStep("global", "private_dns_mode", "hostname")),
        )

        assertEquals(StepOutcome.SKIPPED, report.steps[0].outcome)
        assertEquals(StepFailure.NOT_SUPPORTED, report.steps[0].failure)
        assertEquals(emptyMap(), box.settings)
    }

    @Test
    fun `store install opens the page, then is confirmed and undone`() = runTest {
        val report = engine.apply(profile(), DEVICE, catalogOf(VLC), recipe(InstallAppStep("vlc")))

        assertEquals(StepOutcome.WAITING_FOR_USER, report.steps[0].outcome)
        assertEquals(
            listOf("am", "start", "-a", "android.intent.action.VIEW", "-d", "market://details?id=org.videolan.vlc"),
            box.commands.last(),
        )
        assertFalse(engine.confirmStoreInstall(profile(), DEVICE, "test", VLC))

        box.installed += "org.videolan.vlc"
        assertTrue(engine.confirmStoreInstall(profile(), DEVICE, "test", VLC))
        assertTrue(engine.confirmStoreInstall(profile(), DEVICE, "test", VLC))
        assertEquals(1, engine.activeChanges(DEVICE).size)

        engine.rollback(DEVICE)

        assertFalse("org.videolan.vlc" in box.installed)
        assertEquals(listOf("pm", "uninstall", "org.videolan.vlc"), box.commands.last())
    }

    @Test
    fun `Fire OS opens the Amazon Appstore`() = runTest {
        engine.apply(profile(DeviceFamily.FIRE_OS, 28, "AFTKA"), DEVICE, catalogOf(VLC), recipe(InstallAppStep("vlc")))

        assertEquals(
            listOf("am", "start", "-a", "android.intent.action.VIEW", "-d", "amzn://apps/android?p=org.videolan.vlc"),
            box.commands.last(),
        )
    }

    @Test
    fun `box without a store app skips store installs`() = runTest {
        box.noStoreApp = true

        val result = engine.applyStep(profile(), DEVICE, catalogOf(VLC), "test", InstallAppStep("vlc"))

        assertEquals(StepOutcome.SKIPPED, result.outcome)
        assertEquals(StepFailure.NO_STORE_ON_BOX, result.failure)
    }

    @Test
    fun `app already there is not touched nor uninstalled on undo`() = runTest {
        box.installed += "org.videolan.vlc"

        val report = engine.apply(profile(), DEVICE, catalogOf(VLC), recipe(InstallAppStep("vlc")))
        engine.rollback(DEVICE)

        assertEquals(StepOutcome.SKIPPED, report.steps[0].outcome)
        assertTrue("org.videolan.vlc" in box.installed)
    }

    @Test
    fun `apk install is verified, journaled and undone`() = runTest {
        apks.installable += APK_APP.packageName

        val report = engine.apply(profile(), DEVICE, catalogOf(APK_APP), recipe(InstallAppStep("player")))

        assertEquals(StepOutcome.APPLIED, report.steps[0].outcome)
        assertTrue(APK_APP.packageName in box.installed)
        assertEquals(listOf("player"), apks.fetched)

        engine.rollback(DEVICE)

        assertFalse(APK_APP.packageName in box.installed)
    }

    @Test
    fun `apk that fails verification stops the recipe`() = runTest {
        apks.fail = true
        box.installed += "com.example.ads"

        val report = engine.apply(
            profile(), DEVICE, catalogOf(APK_APP),
            recipe(InstallAppStep("player"), DisablePackageStep("com.example.ads")),
        )

        assertEquals(1, report.steps.size)
        assertEquals(StepOutcome.FAILED, report.steps[0].outcome)
        assertEquals(StepFailure.FILE_NOT_VERIFIED, report.steps[0].failure)
        assertEquals(emptySet(), box.disabled)
        assertFalse(box.events.any { it.startsWith("install") })
        assertEquals(emptyList(), journal.read(DEVICE))
    }

    @Test
    fun `apk install without an installer is not allowed (Play edition)`() = runTest {
        val play = RecipeEngine(box, journal)

        val result = play.applyStep(profile(), DEVICE, catalogOf(APK_APP), "test", InstallAppStep("player"))

        assertEquals(StepFailure.NOT_ALLOWED, result.failure)
        assertEquals(emptyList(), journal.read(DEVICE))
    }

    @Test
    fun `failed command is journaled as failed and stops`() = runTest {
        box.installed += "com.example.a"
        box.installed += "com.example.b"
        box.failOn = "pm disable-user --user 0 com.example.a"

        val report = engine.apply(
            profile(), DEVICE, catalogOf(),
            recipe(DisablePackageStep("com.example.a"), DisablePackageStep("com.example.b")),
        )

        assertEquals(1, report.steps.size)
        assertEquals(StepFailure.REFUSED, report.steps[0].failure)
        assertEquals(JournalStatus.FAILED, journal.read(DEVICE).single().status)
        assertEquals(emptyList(), engine.activeChanges(DEVICE))
        assertFalse(box.commandLines.any { it.contains("com.example.b") })
    }

    @Test
    fun `progress events come in order`() = runTest {
        box.installed += "com.example.a"
        val events = ArrayList<StepEvent>()

        engine.apply(profile(), DEVICE, catalogOf(), recipe(DisablePackageStep("com.example.a"), DisablePackageStep("com.example.x")), events::add)

        assertEquals(4, events.size)
        assertEquals(StepEvent.Started("test", DisablePackageStep("com.example.a"), 0, 2), events[0])
        assertEquals(StepOutcome.APPLIED, assertIs<StepEvent.Finished>(events[1]).result.outcome)
        assertIs<StepEvent.Started>(events[2])
        assertEquals(StepOutcome.SKIPPED, assertIs<StepEvent.Finished>(events[3]).result.outcome)
    }

    @Test
    fun `pending entry left by a crash is undone`() = runTest {
        box.installed += "com.example.ads"
        box.disabled += "com.example.ads"
        journal.append(
            DEVICE,
            JournalEntry("x", Instant.now(), "test", "Disabled com.example.ads", EnablePackageUndo("com.example.ads"), JournalStatus.PENDING),
        )

        val rollback = engine.rollback(DEVICE)

        assertEquals(1, rollback.undone)
        assertEquals(emptySet(), box.disabled)
    }

    @Test
    fun `rollback runs newest first`() = runTest {
        box.installed += "com.example.a"
        box.installed += "com.example.b"
        engine.apply(profile(), DEVICE, catalogOf(), recipe(DisablePackageStep("com.example.a"), DisablePackageStep("com.example.b")))
        box.commands.clear()

        engine.rollback(DEVICE)

        assertEquals(listOf(listOf("pm", "enable", "com.example.b"), listOf("pm", "enable", "com.example.a")), box.commands)
    }

    @Test
    fun `an undo the box refuses is reported and stays active`() = runTest {
        box.installed += "com.example.a"
        engine.apply(profile(), DEVICE, catalogOf(), recipe(DisablePackageStep("com.example.a")))
        box.failOn = "pm enable"

        val rollback = engine.rollback(DEVICE)

        assertFalse(rollback.succeeded)
        assertEquals(listOf("Disabled com.example.a"), rollback.failures)
        assertEquals(1, engine.activeChanges(DEVICE).size)
    }

    @Test
    fun `DNS that cuts the Internet is undone`() = runTest {
        val catalog = RealCatalog.catalog
        val dns = catalog.findRecipe("dns-adguard")!!
        box.settings["global/private_dns_mode"] = "opportunistic"
        box.internet = false

        var last: StepResult? = null
        for (step in dns.steps) last = engine.applyStep(profile(), DEVICE, catalog, dns.id, step)

        assertEquals(StepFailure.NO_INTERNET, last!!.failure)
        assertEquals(4, box.commands.count { it.take(2) == listOf("ping", "-c") })
        assertTrue(box.commands.contains(listOf("ping", "-c", "1", "-W", "5", "connectivitycheck.gstatic.com")))

        val undo = engine.undoRecipe(DEVICE, dns.id)

        assertEquals(2, undo.undone)
        assertEquals("opportunistic", box.settings["global/private_dns_mode"])
        assertFalse("global/private_dns_specifier" in box.settings)
    }

    @Test
    fun `Internet check waits for a late validation and accepts dropped pings`() = runTest {
        box.internetFailuresFirst = 2
        assertEquals(StepOutcome.APPLIED, engine.applyStep(profile(), DEVICE, catalogOf(), "dns", CheckInternetStep).outcome)

        box.dropsPing = true
        assertEquals(StepOutcome.APPLIED, engine.applyStep(profile(), DEVICE, catalogOf(), "dns", CheckInternetStep).outcome)
    }

    @Test
    fun `undo of one recipe leaves the others`() = runTest {
        box.installed += "com.example.a"
        engine.applyStep(profile(), DEVICE, catalogOf(), "debloat", DisablePackageStep("com.example.a"))
        engine.applyStep(profile(), DEVICE, catalogOf(), "dns", SetSettingStep("global", "private_dns_mode", "hostname"))

        val undo = engine.undoRecipe(DEVICE, "dns")

        assertEquals(1, undo.undone)
        assertTrue("com.example.a" in box.disabled)
        assertEquals(listOf("debloat"), engine.activeChanges(DEVICE).map { it.recipeId })
    }

    @Test
    fun `apk home is installed, journaled, then opened without force-stop`() = runTest {
        val catalog = RealCatalog.catalog
        val app = catalog.findApp("novaui")!!
        apks.installable += app.packageName
        val home = catalog.findRecipe("home-novaui")!!

        val results = home.steps.map { engine.applyStep(profile(), DEVICE, catalog, home.id, it) }

        val open = "monkey -p ${app.packageName} -c $LEANBACK 1"
        assertEquals(listOf(StepOutcome.APPLIED, StepOutcome.APPLIED), results.map { it.outcome })
        assertTrue(box.events.indexOf("install novaui.apk") in 0 until box.events.indexOf(open))
        assertFalse(box.commandLines.any { "force-stop" in it || "accessibility" in it })
        assertIs<UninstallPackageUndo>(engine.activeChanges(DEVICE).single().undo)
    }

    @Test
    fun `app with only a phone launcher is opened with the launcher category`() = runTest {
        box.installed += "tv.novafast.ui"
        box.noLeanbackLauncher += "tv.novafast.ui"

        val result = engine.applyStep(profile(), DEVICE, RealCatalog.catalog, "home-novaui", OpenAppStep("novaui"))

        assertEquals(StepOutcome.APPLIED, result.outcome)
        assertEquals(listOf("monkey", "-p", "tv.novafast.ui", "-c", "android.intent.category.LAUNCHER", "1"), box.commands.last())
    }

    @Test
    fun `app that cannot be opened does not stop the run`() = runTest {
        box.installed += "tv.novafast.ui"
        box.failOn = "monkey"

        val result = engine.applyStep(profile(), DEVICE, RealCatalog.catalog, "home-novaui", OpenAppStep("novaui"))

        assertEquals(StepOutcome.SKIPPED, result.outcome)
        assertEquals(StepFailure.REFUSED, result.failure)
        assertEquals(emptyList(), engine.activeChanges(DEVICE))
    }

    @Test
    fun `handler lines are parsed`() {
        val handlers = RecipeEngine.parseHandlers("priority=0 preferredOrder=0\n  com.google.android.tvlauncher/.MainActivity\r\nNo activities\n")

        assertEquals(setOf("com.google.android.tvlauncher"), handlers)
    }

    private companion object {
        const val DEVICE = "abc123"
        const val LEANBACK = "android.intent.category.LEANBACK_LAUNCHER"
        val TEXT = LocalizedText("Title", "Titre")
        val VLC = CatalogApp(
            "vlc", "VLC", "VideoLAN", "org.videolan.vlc",
            AppInstall(InstallMethod.STORE, listOf(AppStore.GOOGLE_PLAY, AppStore.AMAZON_APPSTORE)),
        )
        val APK_APP = CatalogApp(
            "player", "Player", "Publisher", "com.example.player",
            AppInstall(InstallMethod.APK, url = "https://example.org/player.apk", sha256 = "a".repeat(64), size = 10),
        )
    }
}
