package tv.clairbox.android.scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Ipv4Test {
    private fun ip(text: String): Int = Ipv4.parse(text)!!

    @Test
    fun `parses and formats dotted addresses`() {
        assertEquals("192.168.1.20", Ipv4.format(ip("192.168.1.20")))
        assertEquals("0.0.0.0", Ipv4.format(ip("0.0.0.0")))
        assertEquals("255.255.255.255", Ipv4.format(ip("255.255.255.255")))
    }

    @Test
    fun `refuses anything that is not four plain octets`() {
        listOf(
            "", "192.168.1", "192.168.1.1.1", "192.168.1.256", "192.168.01.1", "192.168.1.-1", "192.168.1.+1",
            " 192.168.1.1", "192.168.1.1 ", "a.b.c.d", "192..1.1", "1234.1.1.1", "192.168.1.1/24",
        ).forEach { assertNull(it, Ipv4.parse(it)) }
    }

    @Test
    fun `a slash 24 gives the 253 other hosts`() {
        val hosts = Ipv4.scanRange(ip("192.168.1.10"), 24)
        assertEquals(253, hosts.size)
        assertEquals("192.168.1.1", hosts.first())
        assertEquals("192.168.1.254", hosts.last())
        assertFalse("192.168.1.10" in hosts)
        assertFalse("192.168.1.0" in hosts)
        assertFalse("192.168.1.255" in hosts)
    }

    @Test
    fun `a larger network is narrowed to the slash 24 around the phone`() {
        val hosts = Ipv4.scanRange(ip("10.0.42.7"), 16)
        assertEquals(253, hosts.size)
        assertTrue(hosts.all { it.startsWith("10.0.42.") })
        assertEquals("10.0.42.0/24", Ipv4.scannedNetwork(ip("10.0.42.7"), 16))
    }

    @Test
    fun `a smaller network is scanned whole`() {
        val hosts = Ipv4.scanRange(ip("192.168.1.130"), 25)
        assertEquals(125, hosts.size)
        assertEquals("192.168.1.129", hosts.first())
        assertEquals("192.168.1.254", hosts.last())
        assertEquals("192.168.1.128/25", Ipv4.scannedNetwork(ip("192.168.1.130"), 25))
    }

    @Test
    fun `point to point and invalid prefixes give nothing`() {
        assertTrue(Ipv4.scanRange(ip("192.168.1.1"), 31).isEmpty())
        assertTrue(Ipv4.scanRange(ip("192.168.1.1"), 32).isEmpty())
        assertTrue(Ipv4.scanRange(ip("192.168.1.1"), 33).isEmpty())
        assertTrue(Ipv4.scanRange(ip("192.168.1.1"), -1).isEmpty())
    }

    @Test
    fun `high addresses keep their unsigned value`() {
        val hosts = Ipv4.scanRange(ip("200.1.2.3"), 24)
        assertEquals("200.1.2.1", hosts.first())
        assertEquals("200.1.2.254", hosts.last())
    }
}
