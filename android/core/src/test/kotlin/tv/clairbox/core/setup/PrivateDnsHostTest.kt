package tv.clairbox.core.setup

import kotlinx.coroutines.test.runTest
import tv.clairbox.core.adb.ShellToken
import tv.clairbox.core.catalog.CheckInternetStep
import tv.clairbox.core.catalog.RealCatalog
import tv.clairbox.core.catalog.SetSettingStep
import tv.clairbox.core.devices.DeviceFamily
import tv.clairbox.core.devices.DeviceProfile
import tv.clairbox.core.recipes.MemoryJournalStore
import tv.clairbox.core.recipes.RecipeEngine
import tv.clairbox.core.recipes.StepFailure
import tv.clairbox.core.recipes.StepResult
import tv.clairbox.core.testing.FakeBox
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration

class PrivateDnsHostTest {
    private fun box(family: DeviceFamily = DeviceFamily.GOOGLE_TV, model: String = "MIBOX3", sdk: Int = 31) =
        DeviceProfile("10.0.0.2:5555", "Xiaomi", model, "12", sdk, family, null, 4L shl 30, "com.google.android.tvlauncher", emptySet(), "once")

    private fun host(text: String): ShellToken = assertIs<PrivateDnsHostResult.Valid>(PrivateDnsHost.parse(text)).host

    @Test
    fun `valid host names come out lower case and safe`() {
        val cases = mapOf(
            "dns.quad9.net" to "dns.quad9.net",
            "  DNS.Quad9.NET \r\n" to "dns.quad9.net",
            "abc123.dns.nextdns.io" to "abc123.dns.nextdns.io",
            "xn--bcher-kva.example" to "xn--bcher-kva.example",
            "a-b.c-d.example" to "a-b.c-d.example",
            "1abc.example" to "1abc.example",
            "bücher.example" to "xn--bcher-kva.example",
        )
        for ((input, expected) in cases) {
            assertEquals(expected, host(input).value, input)
            assertTrue(ShellToken.isSafe(expected))
            assertEquals(expected, PrivateDnsHost.normalize(input))
        }
    }

    @Test
    fun `everything else is refused with a reason`() {
        val cases = listOf(
            null to PrivateDnsHostError.EMPTY,
            "" to PrivateDnsHostError.EMPTY,
            "   " to PrivateDnsHostError.EMPTY,
            "1.1.1.1" to PrivateDnsHostError.IP_ADDRESS,
            "8.8.8.8 " to PrivateDnsHostError.IP_ADDRESS,
            "999.1.1.1" to PrivateDnsHostError.IP_ADDRESS,
            "2606:4700:4700::1111" to PrivateDnsHostError.IP_ADDRESS,
            "[2606:4700:4700::1111]" to PrivateDnsHostError.IP_ADDRESS,
            "::1" to PrivateDnsHostError.IP_ADDRESS,
            "dns quad9.net" to PrivateDnsHostError.NOT_JUST_A_NAME,
            "dns.quad9.net extra" to PrivateDnsHostError.NOT_JUST_A_NAME,
            "https://dns.quad9.net" to PrivateDnsHostError.NOT_JUST_A_NAME,
            "tls://dns.quad9.net" to PrivateDnsHostError.NOT_JUST_A_NAME,
            "dns.quad9.net/dns-query" to PrivateDnsHostError.NOT_JUST_A_NAME,
            "dns.quad9.net:853" to PrivateDnsHostError.NOT_JUST_A_NAME,
            "user@dns.quad9.net" to PrivateDnsHostError.NOT_JUST_A_NAME,
            "dns.quad9.net?x=1" to PrivateDnsHostError.NOT_JUST_A_NAME,
            "dns.quad9.net;reboot" to PrivateDnsHostError.BAD_CHARACTERS,
            "dns$(id).example" to PrivateDnsHostError.BAD_CHARACTERS,
            "dns_quad9.example" to PrivateDnsHostError.BAD_CHARACTERS,
            "dns_é.example" to PrivateDnsHostError.BAD_CHARACTERS,
            "-dns.example" to PrivateDnsHostError.BAD_SHAPE,
            "dns-.example" to PrivateDnsHostError.BAD_SHAPE,
            "dns.-example" to PrivateDnsHostError.BAD_SHAPE,
            "localhost" to PrivateDnsHostError.BAD_SHAPE,
            "dns..quad9.net" to PrivateDnsHostError.BAD_SHAPE,
            ".dns.quad9.net" to PrivateDnsHostError.BAD_SHAPE,
            "dns.quad9.net." to PrivateDnsHostError.BAD_SHAPE,
        )
        for ((input, expected) in cases) {
            assertEquals(PrivateDnsHostResult.Invalid(expected), PrivateDnsHost.parse(input), input.toString())
            assertNull(PrivateDnsHost.normalize(input))
        }
    }

    @Test
    fun `label and total length limits hold`() {
        val label63 = "a".repeat(63)
        host("$label63.example")
        assertEquals(PrivateDnsHostResult.Invalid(PrivateDnsHostError.BAD_SHAPE), PrivateDnsHost.parse("${label63}a.example"))

        val longest = listOf(label63, label63, label63, "b".repeat(61)).joinToString(".")
        assertEquals(253, longest.length)
        host(longest)
        assertEquals(PrivateDnsHostResult.Invalid(PrivateDnsHostError.BAD_SHAPE), PrivateDnsHost.parse(longest + "b"))
    }

    @Test
    fun `custom steps are the catalog DNS steps with another host`() {
        val adguard = host("dns.adguard-dns.com")

        assertEquals(RealCatalog.catalog.findRecipe("dns-adguard")!!.steps, PrivateDnsSteps.of(adguard))
        assertEquals(PrivateDnsSteps.of(adguard), CustomPrivateDns.recipe(adguard).steps)
    }

    @Test
    fun `custom DNS comes last with the same steps and is never in the catalog`() {
        val catalog = RealCatalog.catalog
        assertNull(catalog.findRecipe(CustomPrivateDns.RECIPE_ID))

        val plan = SetupPlanner.plan(
            catalog, box(),
            SetupChoices(listOf("install-vlc"), dnsRecipe = CustomPrivateDns.RECIPE_ID, customDnsHost = "DNS.Quad9.net"),
        )

        assertEquals(
            listOf(
                SetSettingStep("global", "private_dns_specifier", "dns.quad9.net"),
                SetSettingStep("global", "private_dns_mode", "hostname"),
                CheckInternetStep,
            ),
            plan.steps.takeLast(3).map { it.step },
        )
        assertTrue(plan.steps.takeLast(3).all { it.recipeId == "dns-custom" })
    }

    @Test
    fun `custom DNS is left out where private DNS is not offered`() {
        val choices = SetupChoices(emptyList(), dnsRecipe = CustomPrivateDns.RECIPE_ID, customDnsHost = "dns.quad9.net")

        for (device in listOf(box(DeviceFamily.FIRE_OS, "AFTKM", 30), box(sdk = 26))) {
            val plan = SetupPlanner.plan(RealCatalog.catalog, device, choices)
            assertTrue(plan.isEmpty)
            assertTrue(PlanWarning.STEPS_LEFT_OUT in plan.warnings)
        }
    }

    @Test
    fun `an invalid custom host never reaches the plan`() {
        for (host in listOf("1.1.1.1", "https://dns.quad9.net", null)) {
            val plan = SetupPlanner.plan(RealCatalog.catalog, box(), SetupChoices(emptyList(), dnsRecipe = CustomPrivateDns.RECIPE_ID, customDnsHost = host))
            assertTrue(plan.isEmpty)
            assertTrue(PlanWarning.STEPS_LEFT_OUT in plan.warnings)
        }
    }

    @Test
    fun `custom DNS that cuts the Internet is put back`() = runTest {
        val fake = FakeBox()
        fake.settings["global/private_dns_mode"] = "opportunistic"
        fake.settings["global/private_dns_specifier"] = "old.example.net"
        fake.internet = false
        val engine = RecipeEngine(fake, MemoryJournalStore(), internetRetryDelay = Duration.ZERO)
        val plan = SetupPlanner.plan(
            RealCatalog.catalog, box(),
            SetupChoices(emptyList(), dnsRecipe = CustomPrivateDns.RECIPE_ID, customDnsHost = "dns.quad9.net"),
        )

        var last: StepResult? = null
        for (planned in plan.steps) last = engine.applyStep(box(), "abc123", RealCatalog.catalog, planned.recipeId, planned.step)

        assertEquals(StepFailure.NO_INTERNET, last!!.failure)
        assertEquals("dns.quad9.net", fake.settings["global/private_dns_specifier"])
        val undo = engine.undoRecipe("abc123", CustomPrivateDns.RECIPE_ID)

        assertEquals(2, undo.undone)
        assertEquals("opportunistic", fake.settings["global/private_dns_mode"])
        assertEquals("old.example.net", fake.settings["global/private_dns_specifier"])
    }
}
