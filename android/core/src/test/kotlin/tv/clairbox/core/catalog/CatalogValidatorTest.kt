package tv.clairbox.core.catalog

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

/** Ports of the desktop validator tests, on the real catalog changed in memory. */
class CatalogValidatorTest {
    private val real = RealCatalog.catalog

    private fun Catalog.replaceApp(app: CatalogApp) = copy(apps = apps.map { if (it.id == app.id) app else it })

    private fun Catalog.replaceRecipe(recipe: CatalogRecipe) =
        copy(recipes = recipes.map { if (it.id == recipe.id) recipe else it })

    private fun assertRefused(catalog: Catalog, containing: String? = null) {
        val errors = CatalogValidator.validate(catalog)
        assertTrue(errors.isNotEmpty(), "expected errors")
        if (containing != null) assertTrue(errors.any { containing in it }, "no error with '$containing' in $errors")
    }

    @Test
    fun `the real catalog is valid`() {
        assertEquals(emptyList<String>(), CatalogValidator.validate(real))
    }

    @Test
    fun `the real catalog has the expected shape`() {
        val novaui = real.findApp("novaui")!!

        assertEquals("tv.novafast.ui", novaui.packageName)
        assertEquals(InstallMethod.APK, novaui.install.method)
        assertEquals("https://novafast.tv/download/novaui-0.3.0.apk", novaui.install.url)
        assertEquals("d93fa6b548087de01b4a64a3818e479114eac527048b0893ee63d0460fdf1880", novaui.install.sha256)
        assertEquals(1964472L, novaui.install.size)
        assertTrue(novaui.ours)
        assertNull(novaui.card)
        assertFalse(real.players.any { it.id == "novaui" })
        assertEquals(listOf("home-novaui", "home-projectivy"), real.homeRecipes.map { it.id })
        assertEquals(listOf("dns-adguard", "dns-cloudflare-security"), real.dnsRecipes.map { it.id })
        assertSame(novaui, real.appOf(real.findRecipe("home-novaui")!!))
        assertEquals(
            "https://play.google.com/store/apps/details?id=com.spocky.projengmenu",
            real.findApp("projectivy")!!.infoUrl,
        )
        assertEquals(listOf("install-vlc", "install-xplore"), real.plainRecipes.map { it.id })
        assertEquals(456, real.modelRecipes.size)
        assertTrue(real.modelRecipes.all { it.id.startsWith("debloat-") && it.source != null })
        assertEquals(
            listOf(
                SetSettingStep("global", "private_dns_specifier", "dns.adguard-dns.com"),
                SetSettingStep("global", "private_dns_mode", "hostname"),
                CheckInternetStep,
            ),
            real.findRecipe("dns-adguard")!!.steps,
        )
    }

    @Test
    fun `model lists match a box by device or model, without case`() {
        val recipe = real.modelRecipes.first()
        val match = recipe.match!!
        val device = match.devices.firstOrNull()
        val model = match.models.firstOrNull()

        if (device != null) assertTrue(recipe in real.modelRecipesFor(device.uppercase(), ""))
        if (model != null) assertTrue(recipe in real.modelRecipesFor("", model.lowercase()))
        assertTrue(real.modelRecipesFor("", "").isEmpty())
    }

    @Test
    fun `the catalog survives a JSON round trip`() {
        val json = CatalogLoader.json.encodeToString(Catalog.serializer(), real)

        assertEquals(real, CatalogLoader.parse(json.toByteArray()))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "http://play.google.com/store/apps/details?id=x.y",
            "https://user:pw@play.google.com/store",
            "https://play.google.com:8443/store",
            "https://203.0.113.5/store",
            "https://[2001:db8::1]/store",
            "https://play.google.com/store#frag",
            "ftp://play.google.com/store",
            "not a url",
        ],
    )
    fun `infoUrl must be a plain https page`(url: String) {
        val broken = real.replaceApp(real.findApp("projectivy")!!.copy(infoUrl = url))

        assertRefused(broken, "infoUrl")
    }

    @Test
    fun `open-app must follow the install of the same app`() {
        val home = real.findRecipe("home-novaui")!!
        val variants = listOf(
            listOf(OpenAppStep("novaui"), InstallAppStep("novaui")),
            listOf(InstallAppStep("novaui"), OpenAppStep("projectivy")),
            listOf(InstallAppStep("novaui"), OpenAppStep("nope")),
        )

        for (steps in variants) assertRefused(real.replaceRecipe(home.copy(steps = steps)))
    }

    @Test
    fun `our player comes first and never alone`() {
        val players = real.players
        val reordered = real.copy(apps = players.drop(1) + players[0])
        val alone = real.copy(
            apps = listOf(players[0], real.findApp("vlc")!!.copy(card = null), real.findApp("xplore")!!),
            recipes = real.recipes.filter { it.steps.none { step -> step.appId in setOf("novaui", "projectivy") } },
            homes = emptyList(),
        )

        assertRefused(reordered, "ours")
        assertRefused(alone, "three other players")
    }

    @Test
    fun `unknown criteria, repeated criteria, bad dates and missing stores are refused`() {
        val vlc = real.findApp("vlc")!!
        val card = vlc.card!!

        assertRefused(real.replaceApp(vlc.copy(card = card.copy(features = listOf("best-player")))), "criteria")
        assertRefused(real.replaceApp(vlc.copy(card = card.copy(features = listOf("free", "free")))), "criteria")
        assertRefused(real.replaceApp(vlc.copy(card = card.copy(checkedOn = "2026-02-30"))), "yyyy-MM-dd")
        assertRefused(real.replaceApp(vlc.copy(card = card.copy(checkedOn = "26-01-01"))), "yyyy-MM-dd")
        assertRefused(real.replaceApp(vlc.copy(install = AppInstall(InstallMethod.STORE))), "official stores")
        assertRefused(real.replaceApp(vlc.copy(install = AppInstall(InstallMethod.STORE, listOf("fdroid")))))
        assertRefused(real.replaceApp(vlc.copy(install = AppInstall("sideload"))), "unknown install method")
    }

    @Test
    fun `APK installs need a hash and a size, and no store list`() {
        val novaui = real.findApp("novaui")!!
        val install = novaui.install

        assertRefused(real.replaceApp(novaui.copy(install = install.copy(sha256 = install.sha256!!.uppercase()))))
        assertRefused(real.replaceApp(novaui.copy(install = install.copy(sha256 = null))))
        assertRefused(real.replaceApp(novaui.copy(install = install.copy(size = 0))))
        assertRefused(real.replaceApp(novaui.copy(install = install.copy(size = CatalogValidator.MAX_APK_SIZE + 1))))
        assertRefused(real.replaceApp(novaui.copy(install = install.copy(stores = listOf("play")))))
    }

    @Test
    fun `a pack with an unknown recipe is refused`() {
        val pack = real.packs[0]

        assertRefused(real.copy(packs = listOf(pack.copy(recipes = listOf("nope")))), "unknown recipe")
    }

    @Test
    fun `a model list may only disable apps nobody uses`() {
        val netflix = CatalogRecipe(
            "debloat-x", Samples.text(), Samples.text(),
            listOf(DisablePackageStep("com.netflix.ninja")), RecipeMatch(listOf("x1")),
        )
        val install = netflix.copy(steps = listOf(InstallAppStep("vlc")))
        val unsafeName = netflix.copy(steps = listOf(DisablePackageStep("com.example.ads")), match = RecipeMatch(listOf("x 1")))
        val noKey = netflix.copy(steps = listOf(DisablePackageStep("com.example.ads")), match = RecipeMatch())

        assertRefused(real.copy(recipes = real.recipes + netflix), "kept by default")
        assertRefused(real.copy(recipes = real.recipes + install), "may only disable apps")
        assertRefused(real.copy(recipes = real.recipes + unsafeName), "safe device")
        assertRefused(real.copy(recipes = real.recipes + noKey), "safe device")
    }

    @Test
    fun `a DNS recipe sets private DNS, then checks the Internet`() {
        val dns = real.findRecipe("dns-adguard")!!

        assertRefused(real.replaceRecipe(dns.copy(steps = dns.steps.take(2))), "DNS 'dns-adguard'")
        assertRefused(real.replaceRecipe(dns.copy(steps = listOf(CheckInternetStep))), "DNS 'dns-adguard'")
        assertRefused(real.copy(dns = real.dns + "install-vlc"), "DNS 'install-vlc'")
    }

    @Test
    fun `a home only installs and opens apps`() {
        assertRefused(real.copy(homes = real.homes + "dns-adguard"), "Home 'dns-adguard'")
        assertRefused(real.copy(homes = real.homes + "missing"), "Home 'missing'")
    }

    @Test
    fun `the custom DNS id is reserved`() {
        val dns = real.findRecipe("dns-adguard")!!

        assertRefused(
            real.copy(recipes = real.recipes + dns.copy(id = CatalogValidator.CUSTOM_PRIVATE_DNS_RECIPE_ID)),
            "reserved",
        )
    }

    @Test
    fun `ids are lower-case words and unique`() {
        val vlc = real.findRecipe("install-vlc")!!

        assertRefused(real.copy(recipes = real.recipes + vlc), "duplicated")
        assertRefused(real.copy(recipes = real.recipes + vlc.copy(id = "Install-VLC")), "invalid")
        assertRefused(real.copy(apps = real.apps + real.findApp("vlc")!!), "App id 'vlc'")
    }

    @Test
    fun `titles need English and French, and only supported languages`() {
        val vlc = real.findRecipe("install-vlc")!!

        assertRefused(real.replaceRecipe(vlc.copy(title = LocalizedText(mapOf("en" to "Install VLC")))), "French title")
        assertRefused(real.replaceRecipe(vlc.copy(title = LocalizedText(mapOf("en" to "x", "fr" to " ")))), "French title")
        assertRefused(
            real.replaceRecipe(vlc.copy(description = LocalizedText(mapOf("en" to "x", "fr" to "x", "it" to "x")))),
            "unsupported language 'it'",
        )
        assertRefused(
            real.replaceRecipe(vlc.copy(description = LocalizedText(mapOf("en" to "x", "fr" to "x", "de" to "")))),
            "empty 'de'",
        )
    }

    @Test
    fun `a recipe has steps, and the schema and version are checked`() {
        assertRefused(real.replaceRecipe(real.findRecipe("install-vlc")!!.copy(steps = emptyList())), "no steps")
        assertRefused(real.copy(schemaVersion = 2), "schema")
        assertRefused(real.copy(version = 0), "Version")
    }

    @Test
    fun `apps need a publisher and a package name`() {
        val vlc = real.findApp("vlc")!!

        assertRefused(real.replaceApp(vlc.copy(publisher = " ")), "publisher")
        assertRefused(real.replaceApp(vlc.copy(packageName = "vlc")), "package name")
    }
}
