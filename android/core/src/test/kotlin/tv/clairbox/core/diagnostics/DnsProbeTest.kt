package tv.clairbox.core.diagnostics

import kotlinx.coroutines.test.runTest
import tv.clairbox.core.catalog.RealCatalog
import tv.clairbox.core.catalog.SetSettingStep
import tv.clairbox.core.testing.FakeBox
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DnsProbeTest {
    @Test
    fun `ping output is read`() {
        val cases = mapOf(
            "PING doubleclick.net (0.0.0.0) 56(84) bytes of data." to DnsAnswer.BLOCKED,
            "PING doubleclick.net (127.0.0.1) 56(84) bytes of data." to DnsAnswer.BLOCKED,
            "PING6 doubleclick.net (::) 56 data bytes" to DnsAnswer.BLOCKED,
            "PING doubleclick.net (142.250.1.1) 56(84) bytes of data." to DnsAnswer.RESOLVED,
            "ping: unknown host doubleclick.net" to DnsAnswer.NOT_FOUND,
            "ping: doubleclick.net: Name or service not known" to DnsAnswer.NOT_FOUND,
            "something else" to DnsAnswer.UNKNOWN,
        )
        for ((output, expected) in cases) {
            assertEquals(expected, DnsProbe.parse("doubleclick.net", output).answer, output)
        }
    }

    @Test
    fun `baseline skips names the network already blocks`() = runTest {
        val box = FakeBox()
        box.blockedByNetwork += "doubleclick.net"

        val result = DnsProbe.baseline(box, DnsProbe.testDomainsFor("DNS.AdGuard-DNS.com"))

        assertEquals("googleadservices.com", result.domain)
        assertEquals(DnsAnswer.RESOLVED, result.answer)
        assertEquals(
            listOf(listOf("ping", "-c", "1", "-W", "3", "doubleclick.net"), listOf("ping", "-c", "1", "-W", "3", "googleadservices.com")),
            box.commands,
        )
    }

    @Test
    fun `the probe sees the private DNS at work`() = runTest {
        val box = FakeBox()
        box.settings["global/private_dns_mode"] = "hostname"

        assertEquals(DnsAnswer.BLOCKED, DnsProbe.run(box, "malware.testcategory.com").answer)
    }

    @Test
    fun `every catalog DNS has a test name`() {
        for (recipe in RealCatalog.catalog.dnsRecipes) {
            val host = recipe.steps.filterIsInstance<SetSettingStep>().single { it.key == "private_dns_specifier" }.value
            assertTrue(DnsProbe.testDomainsFor(host).isNotEmpty(), host)
        }
    }
}
