package tv.clairbox.core.setup

import tv.clairbox.core.catalog.Catalog
import tv.clairbox.core.catalog.CatalogEdition
import tv.clairbox.core.catalog.CatalogRecipe
import tv.clairbox.core.catalog.CatalogSafety
import tv.clairbox.core.catalog.CheckInternetStep
import tv.clairbox.core.catalog.DisablePackageStep
import tv.clairbox.core.catalog.InstallAppStep
import tv.clairbox.core.catalog.LocalizedText
import tv.clairbox.core.catalog.OpenAppStep
import tv.clairbox.core.catalog.RealCatalog
import tv.clairbox.core.catalog.RecipeMatch
import tv.clairbox.core.catalog.SetSettingStep
import tv.clairbox.core.catalog.forEdition
import tv.clairbox.core.devices.DeviceFamily
import tv.clairbox.core.devices.DeviceProfile
import tv.clairbox.core.devices.SuspicionSignal
import tv.clairbox.core.recipes.Availability
import tv.clairbox.core.recipes.StoreAvailability
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SetupPlannerTest {
    private val catalog = RealCatalog.catalog

    private fun box(
        family: DeviceFamily = DeviceFamily.GOOGLE_TV,
        free: Long? = 4L shl 30,
        device: String = "once",
        model: String = "MIBOX3",
        sdk: Int = 31,
        vararg signals: SuspicionSignal,
    ) = DeviceProfile("10.0.0.2:5555", "Xiaomi", model, "12", sdk, family, null, free, null, signals.toSet(), device)

    private fun apps(plan: SetupPlan) = plan.steps.map { it.step }.filterIsInstance<InstallAppStep>().map { it.appId }

    @Test
    fun `pack and player are merged without duplicates`() {
        val plan = SetupPlanner.plan(catalog, box(), SetupChoices(listOf("install-vlc", "install-xplore"), playerAppId = "vlc"))

        assertEquals(listOf("vlc", "xplore"), apps(plan))
        assertEquals(emptySet(), plan.warnings)
    }

    @Test
    fun `player step uses the player recipe id`() {
        val plan = SetupPlanner.plan(catalog, box(), SetupChoices(emptyList(), playerAppId = "kodi"))

        assertEquals(SetupPlanner.PLAYER_RECIPE_ID, plan.steps.single().recipeId)
    }

    @Test
    fun `no player and no pack gives an empty plan`() {
        assertTrue(SetupPlanner.plan(catalog, box(), SetupChoices(emptyList())).isEmpty)
    }

    @Test
    fun `Fire TV only gets apps from the Amazon Appstore`() {
        val fire = box(DeviceFamily.FIRE_OS, model = "AFTKA", sdk = 30)
        val plan = SetupPlanner.plan(catalog, fire, SetupChoices(listOf("install-vlc", "install-xplore"), playerAppId = "tivimate"))

        assertFalse("tivimate" in apps(plan))
        assertTrue(PlanWarning.STEPS_LEFT_OUT in plan.warnings)
        assertEquals(Availability.NOT_IN_THIS_STORE, StoreAvailability.of(catalog.findApp("tivimate")!!, fire))
        assertEquals(Availability.AVAILABLE, StoreAvailability.of(catalog.findApp("vlc")!!, fire))
    }

    @Test
    fun `box without Play Store cannot use store installs`() {
        val noStore = box(DeviceFamily.ANDROID_TV, signals = arrayOf(SuspicionSignal.NO_PLAY_STORE))

        assertEquals(Availability.NO_STORE_ON_BOX, StoreAvailability.of(catalog.findApp("vlc")!!, noStore))
        assertTrue(SetupPlanner.plan(catalog, noStore, SetupChoices(emptyList(), playerAppId = "vlc")).isEmpty)
    }

    @Test
    fun `low storage is warned`() {
        val plan = SetupPlanner.plan(catalog, box(free = 100L * 1024 * 1024), SetupChoices(emptyList(), playerAppId = "vlc"))

        assertTrue(PlanWarning.LOW_STORAGE in plan.warnings)
    }

    @Test
    fun `private DNS steps are left out where unsupported`() {
        val dnsOnly = catalog.copy(
            recipes = listOf(CatalogRecipe("dns", TEXT, TEXT, listOf(SetSettingStep("global", "private_dns_mode", "hostname")))),
        )

        val plan = SetupPlanner.plan(dnsOnly, box(DeviceFamily.FIRE_OS, model = "AFTKA"), SetupChoices(listOf("dns")))

        assertTrue(plan.isEmpty)
        assertTrue(PlanWarning.STEPS_LEFT_OUT in plan.warnings)
    }

    @Test
    fun `Mi Box 3 gets its tested list without protected or kept apps`() {
        val plan = SetupPlanner.plan(catalog, box(DeviceFamily.ANDROID_TV, sdk = 28), SetupChoices(listOf("install-vlc", "install-xplore"), modelList = true))

        val disabled = plan.steps.map { it.step }.filterIsInstance<DisablePackageStep>().map { it.packageName }
        assertTrue("com.miui.tv.analytics" in disabled)
        assertFalse("com.netflix.ninja" in disabled)
        assertFalse("com.google.android.tvlauncher" in disabled)
        assertTrue(disabled.none { CatalogSafety.isProtected(it) || CatalogSafety.isKeptByDefault(it) })
        assertFalse(PlanWarning.NO_MODEL_LIST in plan.warnings)
        assertEquals(1, plan.modelLists.size)
        // Model list first, then the apps.
        assertIs<DisablePackageStep>(plan.steps.first().step)
        assertIs<InstallAppStep>(plan.steps.last().step)
    }

    @Test
    fun `unknown model is warned`() {
        val plan = SetupPlanner.plan(catalog, box(device = "nothing", model = "Nothing 1"), SetupChoices(emptyList(), modelList = true))

        assertTrue(PlanWarning.NO_MODEL_LIST in plan.warnings)
        assertTrue(plan.isEmpty)
    }

    @Test
    fun `several lists for one box only keep what they share`() {
        val a = CatalogRecipe("debloat-a", TEXT, TEXT, listOf(DisablePackageStep("com.x.one"), DisablePackageStep("com.x.two")), RecipeMatch(listOf("dev")))
        val b = CatalogRecipe("debloat-b", TEXT, TEXT, listOf(DisablePackageStep("com.x.two")), RecipeMatch(listOf("DEV")))
        val two = Catalog(1, 1, Instant.parse("2027-01-01T00:00:00Z"), emptyList(), listOf(a, b))

        val plan = SetupPlanner.plan(two, box(device = "dev"), SetupChoices(emptyList(), modelList = true))

        assertEquals(DisablePackageStep("com.x.two"), plan.steps.single().step)
    }

    @Test
    fun `DNS comes last and is left out on Fire TV`() {
        val choices = SetupChoices(listOf("install-vlc"), homeRecipe = "home-projectivy", playerAppId = "kodi", dnsRecipe = "dns-adguard")

        val plan = SetupPlanner.plan(catalog, box(), choices)
        val fire = SetupPlanner.plan(catalog, box(DeviceFamily.FIRE_OS, device = "karat", model = "AFTKM", sdk = 30), choices)

        assertEquals(CheckInternetStep, plan.steps.last().step)
        assertTrue(plan.steps.any { it.step == InstallAppStep("projectivy") })
        assertTrue(plan.steps.any { it.step == OpenAppStep("projectivy") })
        assertTrue(fire.steps.none { it.recipeId == "dns-adguard" })
    }

    @Test
    fun `Play edition plans no APK and no ad-blocking DNS`() {
        val play = catalog.forEdition(CatalogEdition.PLAY)

        val plan = SetupPlanner.plan(play, box(), SetupChoices(emptyList(), homeRecipe = "home-novaui", playerAppId = "novafast", dnsRecipe = "dns-adguard"))

        assertTrue(plan.isEmpty)
        assertTrue(PlanWarning.STEPS_LEFT_OUT in plan.warnings)
    }

    private companion object {
        val TEXT = LocalizedText("T", "T")
    }
}
