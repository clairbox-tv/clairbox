package tv.clairbox.core.setup

import kotlinx.coroutines.test.runTest
import tv.clairbox.core.catalog.DisablePackageStep
import tv.clairbox.core.catalog.RealCatalog
import tv.clairbox.core.devices.DeviceFamily
import tv.clairbox.core.devices.DeviceProfile
import tv.clairbox.core.recipes.MemoryJournalStore
import tv.clairbox.core.recipes.RecipeEngine
import tv.clairbox.core.recipes.StepEvent
import tv.clairbox.core.recipes.StepFailure
import tv.clairbox.core.recipes.StepOutcome
import tv.clairbox.core.testing.FakeBox
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration

class SetupRunTest {
    private val catalog = RealCatalog.catalog
    private val box = FakeBox()
    private val journal = MemoryJournalStore()
    private val engine = RecipeEngine(box, journal, internetRetryDelay = Duration.ZERO)
    private val device = DeviceProfile(
        "10.0.0.2:5555", "Xiaomi", "MIBOX3", "9", 28, DeviceFamily.ANDROID_TV, null, 4L shl 30,
        "com.google.android.tvlauncher", emptySet(), "once",
    )

    private fun run(choices: SetupChoices) = SetupRun(engine, device, DEVICE, catalog, SetupPlanner.plan(catalog, device, choices))

    @Test
    fun `full run pauses at store pages, then undo everything puts the box back`() = runTest {
        val list = SetupPlanner.matchingLists(catalog, device).single()
        list.steps.filterIsInstance<DisablePackageStep>().forEach { box.installed += it.packageName }
        box.installed += "com.google.android.tvlauncher"
        val setup = run(SetupChoices(listOf("install-vlc"), modelList = true, dnsRecipe = "dns-adguard"))
        val events = ArrayList<StepEvent>()

        val first = setup.run(events::add)

        val waiting = assertIs<RunState.WaitingForStore>(first)
        assertEquals("vlc", waiting.app?.id)
        assertTrue(box.disabled.isNotEmpty())
        assertFalse(setup.confirmStoreInstall())
        box.installed += "org.videolan.vlc"
        assertTrue(setup.confirmStoreInstall())

        assertEquals(RunState.Finished, setup.run(events::add))
        assertTrue(setup.isFinished)
        assertEquals("hostname", box.settings["global/private_dns_mode"])
        assertEquals(setup.plan.steps.size, events.count { it is StepEvent.Finished })
        assertEquals(setup.plan.steps.size, setup.results.size)

        val rollback = engine.rollback(DEVICE)

        assertTrue(rollback.succeeded)
        assertEquals(emptySet(), box.disabled)
        assertFalse("org.videolan.vlc" in box.installed)
        assertFalse("global/private_dns_mode" in box.settings)
        assertFalse("global/private_dns_specifier" in box.settings)
        assertEquals(emptyList(), engine.activeChanges(DEVICE))
    }

    @Test
    fun `a skipped store install is not journaled`() = runTest {
        val setup = run(SetupChoices(listOf("install-vlc")))

        assertIs<RunState.WaitingForStore>(setup.run())
        setup.skipStoreInstall()

        assertEquals(RunState.Finished, setup.run())
        assertEquals(emptyList(), engine.activeChanges(DEVICE))
    }

    @Test
    fun `DNS without Internet is put back and the run goes on`() = runTest {
        box.internet = false
        box.settings["global/private_dns_mode"] = "opportunistic"
        val events = ArrayList<StepEvent>()

        val state = run(SetupChoices(emptyList(), dnsRecipe = "dns-adguard")).run(events::add)

        assertEquals(RunState.Finished, state)
        val undone = assertNotNull(events.filterIsInstance<StepEvent.RecipeUndone>().singleOrNull())
        assertEquals("dns-adguard", undone.recipeId)
        assertEquals(2, undone.report.undone)
        assertEquals("opportunistic", box.settings["global/private_dns_mode"])
        assertFalse("global/private_dns_specifier" in box.settings)
    }

    @Test
    fun `a failure midway stops the run and keeps what was done`() = runTest {
        val list = SetupPlanner.matchingLists(catalog, device).single()
        val packages = list.steps.filterIsInstance<DisablePackageStep>().map { it.packageName }
        packages.forEach { box.installed += it }
        box.failOn = "pm disable-user --user 0 ${packages[1]}"
        val setup = run(SetupChoices(emptyList(), modelList = true))

        val state = assertIs<RunState.Stopped>(setup.run())

        assertEquals(StepFailure.REFUSED, state.failed.result.failure)
        assertEquals(2, setup.nextStep)
        assertEquals(setOf(packages[0]), box.disabled)
        assertEquals(StepOutcome.APPLIED, setup.results[0].result.outcome)
        assertEquals(1, engine.activeChanges(DEVICE).size)
        assertFalse(box.commandLines.any { it.endsWith(packages[2]) })

        engine.rollback(DEVICE)
        assertEquals(emptySet(), box.disabled)
    }

    private companion object {
        const val DEVICE = "abc123"
    }
}
