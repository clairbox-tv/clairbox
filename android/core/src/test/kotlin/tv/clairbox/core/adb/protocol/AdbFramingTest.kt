package tv.clairbox.core.adb.protocol

import java.io.ByteArrayInputStream
import java.io.EOFException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AdbFramingTest {
    @Test
    fun `header is little-endian with checksum and magic`() {
        val payload = "host::".toByteArray()
        val bytes = AdbMessage(AdbProtocol.A_CNXN, 0x01000001, 256 * 1024, payload).encode()

        assertEquals(24 + payload.size, bytes.size)
        assertContentEquals("CNXN".toByteArray(), bytes.copyOfRange(0, 4))
        val header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(AdbProtocol.A_CNXN, header.int)
        assertEquals(0x01000001, header.int)
        assertEquals(262144, header.int)
        assertEquals(payload.size, header.int)
        assertEquals(payload.sumOf { it.toInt() and 0xff }, header.int)
        assertEquals(AdbProtocol.A_CNXN xor -1, header.int)
    }

    @Test
    fun `checksum counts bytes as unsigned`() {
        assertEquals(255 + 1, AdbMessage.checksum(byteArrayOf(-1, 1)))
    }

    @Test
    fun `read gives back what encode wrote`() {
        val sent = AdbMessage(AdbProtocol.A_WRTE, 7, 9, ByteArray(300) { it.toByte() })
        val read = AdbMessage.read(ByteArrayInputStream(sent.encode()))
        assertEquals(sent.command, read.command)
        assertEquals(7, read.arg0)
        assertEquals(9, read.arg1)
        assertContentEquals(sent.payload, read.payload)
    }

    @Test
    fun `read accepts a zero checksum and rejects a wrong one`() {
        val bytes = AdbMessage(AdbProtocol.A_WRTE, 1, 2, byteArrayOf(1, 2, 3)).encode()
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(16, 0)
        AdbMessage.read(ByteArrayInputStream(bytes))

        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(16, 42)
        assertFailsWith<AdbException.ProtocolError> { AdbMessage.read(ByteArrayInputStream(bytes)) }
    }

    @Test
    fun `read rejects bad magic, oversized payloads and truncated input`() {
        val bytes = AdbMessage(AdbProtocol.A_OKAY, 1, 2).encode()
        bytes[20] = 0
        assertFailsWith<AdbException.ProtocolError> { AdbMessage.read(ByteArrayInputStream(bytes)) }

        val big = AdbMessage(AdbProtocol.A_WRTE, 1, 2, ByteArray(5000)).encode()
        assertFailsWith<AdbException.ProtocolError> { AdbMessage.read(ByteArrayInputStream(big), maxPayload = 4096) }

        assertFailsWith<EOFException> { AdbMessage.read(ByteArrayInputStream(big.copyOf(100))) }
    }

    @Test
    fun `banner is parsed into properties and features`() {
        val banner = DeviceBanner.parse(
            "device::ro.product.name=kara;ro.product.model=AFTKRT;ro.product.device=kara;features=shell_v2,cmd,stat_v2;\u0000",
        )
        assertEquals("device", banner.systemType)
        assertEquals("AFTKRT", banner.model)
        assertEquals("kara", banner.productName)
        assertEquals("kara", banner.device)
        assertEquals(setOf("shell_v2", "cmd", "stat_v2"), banner.features)
        assertTrue(banner.supportsShellV2)
        assertFalse("features" in banner.properties)

        val old = DeviceBanner.parse("device::")
        assertEquals("device", old.systemType)
        assertTrue(old.properties.isEmpty())
        assertFalse(old.supportsShellV2)
    }

    @Test
    fun `shell v2 packets are reassembled across chunk boundaries`() {
        val stream = ShellV2.packet(ShellV2.ID_STDOUT, "hello ".toByteArray()) +
            ShellV2.packet(ShellV2.ID_STDERR, "world".toByteArray()) +
            ShellV2.packet(ShellV2.ID_EXIT, byteArrayOf(2))
        val decoder = ShellV2.Decoder()
        val packets = stream.toList().chunked(3).flatMap { decoder.feed(it.toByteArray()) }

        assertEquals(listOf(1, 2, 3), packets.map { it.id })
        assertEquals("hello world", packets.take(2).joinToString("") { String(it.data) })
        assertEquals(2, packets[2].data.single().toInt())
    }
}
