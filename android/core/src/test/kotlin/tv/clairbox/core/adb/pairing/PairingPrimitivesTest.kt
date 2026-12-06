package tv.clairbox.core.adb.pairing

import org.bouncycastle.crypto.InvalidCipherTextException
import tv.clairbox.core.adb.protocol.AdbException
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class PairingPrimitivesTest {
    /** SPAKE2 key of the second vector of [Spake2Test]; expected values from Python's `cryptography` (HKDF, AESGCM). */
    private val keyMaterial = unhex(
        "15f5dc50601e18ff7a6fbea4c1d81fa655dc75138fbbd512f2cb9e7bb4625639" +
            "4948b32674a1283e60ff72879db2f425dcc4906cc3319e17f24bedcbf22b83f5",
    )

    @Test
    fun `cipher key and messages match the reference`() {
        assertEquals("563f849b7147d2582536dbc230eceeec", hex(PairingCipher.deriveKey(keyMaterial)))
        val cipher = PairingCipher(keyMaterial)
        // Counter 0, then counter 1 (little-endian in the first 8 nonce bytes).
        assertEquals(
            "46aef5161bc2d815496894d9409d7ff40ffb5a550717ec88bb445c4812",
            hex(cipher.encrypt("first message".toByteArray())),
        )
        assertEquals(
            "52d02c8f0f013bcca464ba2aaf2ca7cd083537ab1051073726930a5872a59b38" +
                "4d6ae2d68fbd0b5f1ba53a4b97094337cb39e485a34d243c",
            hex(cipher.encrypt(ByteArray(40) { it.toByte() })),
        )
    }

    @Test
    fun `each direction has its own counter`() {
        val alice = PairingCipher(keyMaterial)
        val bob = PairingCipher(keyMaterial)
        val first = alice.encrypt("one".toByteArray())
        val second = alice.encrypt("two".toByteArray())
        val fromBob = bob.encrypt("three".toByteArray())
        assertContentEquals("one".toByteArray(), bob.decrypt(first))
        assertContentEquals("two".toByteArray(), bob.decrypt(second))
        assertContentEquals("three".toByteArray(), alice.decrypt(fromBob))
        assertEquals(3 + PairingCipher.TAG_SIZE, first.size)
    }

    @Test
    fun `tampered data, reordered messages and another key fail to decrypt`() {
        val sender = PairingCipher(keyMaterial)
        val sealed = sender.encrypt("hello".toByteArray())
        val tampered = sealed.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
        assertFailsWith<InvalidCipherTextException> { PairingCipher(keyMaterial).decrypt(tampered) }

        val next = sender.encrypt("again".toByteArray())
        assertFailsWith<InvalidCipherTextException> { PairingCipher(keyMaterial).decrypt(next) } // counter 0 ≠ 1

        val otherKey = keyMaterial.copyOf().also { it[5] = (it[5].toInt() xor 1).toByte() }
        assertFailsWith<InvalidCipherTextException> { PairingCipher(otherKey).decrypt(sealed) }
    }

    @Test
    fun `packets have a 6-byte big-endian header`() {
        val out = ByteArrayOutputStream()
        PairingPackets.write(out, PairingPackets.TYPE_PEER_INFO, ByteArray(0x1234) { 7 })
        val bytes = out.toByteArray()
        assertEquals("010100001234", hex(bytes.copyOf(6)))
        assertEquals(6 + 0x1234, bytes.size)
        assertContentEquals(ByteArray(0x1234) { 7 }, PairingPackets.read(ByteArrayInputStream(bytes), PairingPackets.TYPE_PEER_INFO))
    }

    @Test
    fun `bad packet headers are refused`() {
        fun read(header: String, type: Int = PairingPackets.TYPE_SPAKE2_MSG) =
            PairingPackets.read(ByteArrayInputStream(unhex(header) + ByteArray(64)), type)
        assertFailsWith<AdbException.ProtocolError> { read("020000000020") } // version 2
        assertFailsWith<AdbException.ProtocolError> { read("010100000020") } // PEER_INFO when SPAKE2 is expected
        assertFailsWith<AdbException.ProtocolError> { read("010000000000") } // empty
        assertFailsWith<AdbException.ProtocolError> { read("010000004001") } // 16385 bytes, over kMaxPayloadSize
        assertFailsWith<AdbException.ProtocolError> { read("0100ffffffff") } // negative as a signed int
        assertFailsWith<EOFException> { PairingPackets.read(ByteArrayInputStream(unhex("0100000000")), 0) }
    }

    @Test
    fun `peer info is a zero-padded 8192-byte struct`() {
        val info = PeerInfo(PeerInfo.TYPE_RSA_PUBLIC_KEY, "QAAAA key@name".toByteArray())
        val encoded = info.encode()
        assertEquals(8192, encoded.size)
        assertEquals(0, encoded[0].toInt())
        assertEquals("QAAAA key@name", String(encoded, 1, 14))
        assertEquals(0, encoded[15].toInt())
        val decoded = PeerInfo.decode(encoded)
        assertEquals(PeerInfo.TYPE_RSA_PUBLIC_KEY, decoded.type)
        assertEquals("QAAAA key@name", decoded.text())
        assertFailsWith<AdbException.ProtocolError> { PeerInfo.decode(ByteArray(8191)) }
        assertFailsWith<IllegalArgumentException> { PeerInfo(0, ByteArray(8191)).encode() }
    }

    @Test
    fun `addresses from the TV are parsed`() {
        assertEquals(WirelessAddress("192.168.1.20", 37123), WirelessDebuggingHints.parseAddress("192.168.1.20:37123"))
        assertEquals(WirelessAddress("10.0.0.5", 41005), WirelessDebuggingHints.parseAddress(" 10.0.0.5 : 41005 "))
        assertEquals(WirelessAddress("192.168.1.20", 5555), WirelessDebuggingHints.parseAddress("192,168,1,20:5555"))
        assertEquals("192.168.1.20:37123", WirelessAddress("192.168.1.20", 37123).toString())
        for (bad in listOf("", "192.168.1.20", "192.168.1.20:", ":37123", "192.168.1:37123", "192.168.1.256:1",
            "192.168.01.2:5555", "192.168.1.20:0", "192.168.1.20:65536", "192.168.1.20:123456", "box.local:5555",
            "192.168.1.20:37a23")) {
            assertNull(WirelessDebuggingHints.parseAddress(bad), bad)
        }
    }

    @Test
    fun `pairing codes are six digits`() {
        assertEquals("123456", WirelessDebuggingHints.parseCode("123456"))
        assertEquals("123456", WirelessDebuggingHints.parseCode(" 123 456 "))
        assertEquals("012345", WirelessDebuggingHints.parseCode("012-345"))
        for (bad in listOf("", "12345", "1234567", "12345a", "１２３４５６")) {
            assertNull(WirelessDebuggingHints.parseCode(bad), bad)
        }
    }

    private companion object {
        fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

        fun unhex(text: String): ByteArray = ByteArray(text.length / 2) { text.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
    }
}
