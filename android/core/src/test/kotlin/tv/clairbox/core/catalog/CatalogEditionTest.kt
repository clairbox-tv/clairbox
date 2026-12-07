package tv.clairbox.core.catalog

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CatalogEditionTest {
    private val full = RealCatalog.catalog
    private val play = full.forEdition(CatalogEdition.PLAY)

    @Test
    fun `the full edition is the catalog itself`() {
        assertSame(full, full.forEdition(CatalogEdition.FULL))
        assertEquals(CatalogLoader.parse(RealCatalog.bytes), full.forEdition(CatalogEdition.FULL))
    }

    @Test
    fun `the Play edition has no app installed from an APK`() {
        assertTrue(full.apps.any { it.install.isApk })
        assertFalse(play.apps.any { it.install.isApk })
        assertEquals(full.apps.filterNot { it.install.isApk || it.id in PlayEditionRules.HIDDEN_APPS }, play.apps)
        assertNull(play.findApp("novafast"))
        assertNull(play.findApp("novaui"))
    }

    @Test
    fun `the Play edition never installs nor opens a missing app`() {
        val appIds = play.apps.map { it.id }.toSet()

        for (recipe in play.recipes) {
            for (step in recipe.steps) step.appId?.let { assertTrue(it in appIds, "${recipe.id} uses $it") }
        }
        assertNull(play.findRecipe("home-novaui"))
        assertEquals(listOf("home-projectivy"), play.homes)
    }

    @Test
    fun `the Play edition hides the ad-blocking DNS and the fewer-ads pack`() {
        assertNull(play.findRecipe("dns-adguard"))
        assertEquals(listOf("dns-cloudflare-security"), play.dns)
        assertNull(play.packs.firstOrNull { it.id == "fewer-ads" })
        assertEquals(listOf("essential"), play.packs.map { it.id })
        assertEquals(full.packs.first { it.id == "essential" }, play.packs.single())
    }

    @Test
    fun `the Play edition keeps every model list`() {
        val debloat = { catalog: Catalog -> catalog.recipes.filter { it.id.startsWith("debloat-") } }

        assertEquals(456, debloat(full).size)
        assertEquals(debloat(full), debloat(play))
        assertEquals(full.modelRecipes, play.modelRecipes)
    }

    @Test
    fun `the Play edition is still a valid catalog, with our player gone`() {
        assertEquals(emptyList<String>(), CatalogValidator.validate(play))
        assertFalse(play.players.any { it.card!!.ours })
        // Only general-purpose players: the playlist players are hidden (PlayEditionRules.HIDDEN_APPS).
        assertEquals(listOf("vlc"), play.players.map { it.id })
    }

    @Test
    fun `the counts on the real catalog`() {
        assertEquals(listOf(8, 462, 2, 2, 2), counts(full))
        assertEquals(listOf(3, 460, 1, 1, 1), counts(play))
    }

    @Test
    fun `a recipe that turns on an accessibility service is dropped, and packs are trimmed`() {
        val accessibility = CatalogRecipe(
            "enable-helper", Samples.text(), Samples.text(),
            listOf(
                InstallAppStep("vlc"),
                SetSettingStep("secure", "enabled_accessibility_services", "org.videolan.vlc/.Service"),
            ),
        )
        val switchOn = accessibility.copy(
            id = "switch-on",
            steps = listOf(SetSettingStep("secure", "accessibility_enabled", "1")),
        )
        val pack = CatalogPack("helper", Samples.text(), Samples.text(), listOf("install-vlc", "enable-helper"))
        val onlyHelper = pack.copy(id = "only-helper", recipes = listOf("enable-helper", "switch-on"))
        val catalog = full.copy(
            recipes = full.recipes + accessibility + switchOn,
            packs = full.packs + pack + onlyHelper,
        )

        val filtered = catalog.forEdition(CatalogEdition.PLAY)

        assertTrue(accessibility.steps[1].enablesAccessibilityService)
        assertFalse(SetSettingStep("global", "private_dns_mode", "hostname").enablesAccessibilityService)
        assertNull(filtered.findRecipe("enable-helper"))
        assertNull(filtered.findRecipe("switch-on"))
        assertEquals(listOf("install-vlc"), filtered.packs.first { it.id == "helper" }.recipes)
        assertNull(filtered.packs.firstOrNull { it.id == "only-helper" })
        assertEquals(catalog, catalog.forEdition(CatalogEdition.FULL))
    }

    @Test
    fun `a model-list pack emptied by the filter is kept, others are removed`() {
        val apkOnly = CatalogPack("nova", Samples.text(), Samples.text(), listOf("home-novaui"))
        val modelOnly = apkOnly.copy(id = "debloat-only", modelList = true)
        val catalog = full.copy(packs = full.packs + apkOnly + modelOnly)

        val filtered = catalog.forEdition(CatalogEdition.PLAY)

        assertNull(filtered.packs.firstOrNull { it.id == "nova" })
        assertEquals(emptyList<String>(), filtered.packs.first { it.id == "debloat-only" }.recipes)
    }

    private fun counts(catalog: Catalog) =
        listOf(catalog.apps.size, catalog.recipes.size, catalog.packs.size, catalog.homes.size, catalog.dns.size)
}
