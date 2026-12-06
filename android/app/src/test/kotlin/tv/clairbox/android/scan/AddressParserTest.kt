package tv.clairbox.android.scan

import org.junit.Assert.assertEquals
import org.junit.Test

class AddressParserTest {
    private fun valid(text: String): BoxAddress = (AddressParser.parse(text) as AddressParseResult.Valid).address

    private fun error(text: String): AddressError = (AddressParser.parse(text) as AddressParseResult.Invalid).error

    @Test
    fun `an address alone uses port 5555`() {
        assertEquals(BoxAddress("192.168.1.20", 5555), valid("192.168.1.20"))
        assertEquals("192.168.1.20", valid("192.168.1.20").label)
    }

    @Test
    fun `an address with a port keeps it`() {
        val address = valid("192.168.1.20:37099")
        assertEquals(BoxAddress("192.168.1.20", 37099), address)
        assertEquals("192.168.1.20:37099", address.label)
        assertEquals("192.168.1.20:37099", address.serial)
    }

    @Test
    fun `surrounding blanks are ignored`() {
        assertEquals(BoxAddress("10.0.0.5"), valid("  10.0.0.5\n"))
    }

    @Test
    fun `empty input`() {
        assertEquals(AddressError.EMPTY, error(""))
        assertEquals(AddressError.EMPTY, error("   "))
    }

    @Test
    fun `invalid addresses`() {
        listOf("box.local", "192.168.1", "192.168.1.300", "0.1.2.3", "127.0.0.1", "224.0.0.1", "255.255.255.255", "::1")
            .forEach { assertEquals(it, AddressError.INVALID_ADDRESS, error(it)) }
    }

    @Test
    fun `invalid ports`() {
        listOf("192.168.1.20:", "192.168.1.20:0", "192.168.1.20:65536", "192.168.1.20:12a", "192.168.1.20:123456", "192.168.1.20:5555:1")
            .forEach { assertEquals(it, AddressError.INVALID_PORT, error(it)) }
    }
}
