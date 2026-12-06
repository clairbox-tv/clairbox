package tv.clairbox.core.catalog

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.util.Base64

class MinisignTest {
    // Real vector produced by the minisign CLI (0.11): `minisign -S -m data.json -t "catalog v1"` (desktop tests).
    private val cliPublicKey = """
        untrusted comment: minisign public key A0649ACE700A7776
        RWR2dwpwzppkoP1WmRHXKvbaA3srZzRk+O7Ta+tDNzcW9TNx0Chni0nK
    """.trimIndent()

    private val cliSignature = """
        untrusted comment: signature from minisign secret key
        RUR2dwpwzppkoMqmAyq+EyZYNofWTdQ/BLT2YVpMXaGsUDOJlvwVl7C9+h4qAPS8L/8eT2b6Z7ayAgY1KfOns9pYUHDrO7hBXwg=
        trusted comment: catalog v1
        SjjIyfe3nkttR5iN36mkpzD4LmjdN6+d6lzIbVuVIrI/T+9rnIWJHhrF7NqXgGyH5wwBapa7+gFtaFJAHFrlCg==
    """.trimIndent()

    private val cliData = "{\"hello\":\"world\"}\n".toByteArray()

    @Test
    fun `accepts a real minisign CLI signature and returns its trusted comment`() {
        val key = Minisign.PublicKey.parse(cliPublicKey)

        assertEquals("A0649ACE700A7776", key.keyIdHex)
        assertEquals("catalog v1", Minisign.verify(cliData, cliSignature, key))
        assertEquals("catalog v1", Minisign.verify(cliData, cliSignature.replace("\n", "\r\n"), key))
    }

    @Test
    fun `rejects changed data, changed comment and garbage`() {
        val key = Minisign.PublicKey.parse(cliPublicKey)

        assertNull(Minisign.verify("{\"hello\":\"World\"}\n".toByteArray(), cliSignature, key))
        assertNull(Minisign.verify(cliData, cliSignature.replace("catalog v1", "catalog v9"), key))
        assertNull(Minisign.verify(cliData, "garbage", key))
        assertNull(Minisign.verify(cliData, "", key))
        assertNull(Minisign.verify(cliData, cliSignature.lines().take(3).joinToString("\n"), key))
    }

    @Test
    fun `rejects another key`() {
        val other = Minisign.PublicKey.parse("RWQf6LRCGA9i53mlYecO4IzT51TGPpvWucNSCh1CBM0QTaLn73Y7GFO3")

        assertNull(Minisign.verify(cliData, cliSignature, other))
    }

    @Test
    fun `official key has the documented key id`() {
        assertEquals("6F37D278BE655AEC", OfficialCatalog.publicKey.keyIdHex)
        assertEquals(32, OfficialCatalog.publicKey.key.size)
    }

    @Test
    fun `the real catalog verifies with the official key`() {
        assertEquals(
            "clairbox catalog v7",
            Minisign.verify(RealCatalog.bytes, RealCatalog.signature, OfficialCatalog.publicKey),
        )
    }

    @Test
    fun `one changed byte of the real catalog is rejected`() {
        val tampered = RealCatalog.bytes.copyOf()
        val index = tampered.size / 2
        tampered[index] = (tampered[index].toInt() xor 0x01).toByte()

        assertNull(Minisign.verify(tampered, RealCatalog.signature, OfficialCatalog.publicKey))
        assertNull(Minisign.verify(RealCatalog.bytes + '\n'.code.toByte(), RealCatalog.signature, OfficialCatalog.publicKey))
    }

    @Test
    fun `a signature with another key id is rejected even if the key matches`() {
        val signer = TestSigner()
        val data = "data".toByteArray()
        val otherId = signer.keyId.copyOf().also { it[0] = (it[0].toInt() xor 0xFF).toByte() }

        assertEquals("test catalog", Minisign.verify(data, signer.sign(data), signer.publicKey))
        assertNull(Minisign.verify(data, signer.sign(data, signedKeyId = otherId), signer.publicKey))
    }

    @Test
    fun `the real signature with its key id changed is rejected`() {
        val lines = RealCatalog.signature.lines().toMutableList()
        val block = Base64.getDecoder().decode(lines[1])
        block[2] = (block[2].toInt() xor 0x01).toByte()
        lines[1] = Base64.getEncoder().encodeToString(block)

        assertNull(Minisign.verify(RealCatalog.bytes, lines.joinToString("\n"), OfficialCatalog.publicKey))
    }

    @Test
    fun `legacy Ed and prehashed ED are accepted, any other algorithm is not`() {
        val signer = TestSigner()
        val data = "{\"x\":1}".toByteArray()

        assertEquals("legacy", Minisign.verify(data, signer.sign(data, "legacy", algorithm = "Ed"), signer.publicKey))
        assertEquals("hashed", Minisign.verify(data, signer.sign(data, "hashed", algorithm = "ED"), signer.publicKey))
        // A legacy signature presented as prehashed (and the reverse) does not verify.
        val legacy = signer.sign(data, algorithm = "Ed")
        assertNull(Minisign.verify(data, legacy.replaceFirst(legacy.lines()[1], swapAlgorithm(legacy.lines()[1], "ED")), signer.publicKey))
        assertNull(Minisign.verify(data, signer.sign(data, algorithm = "Ex"), signer.publicKey))
        assertNull(Minisign.verify(data, signer.sign(data, algorithm = "ed"), signer.publicKey))
    }

    @Test
    fun `a missing comment prefix is rejected`() {
        val signer = TestSigner()
        val data = "x".toByteArray()
        val good = signer.sign(data)

        assertNull(Minisign.verify(data, good.replace("trusted comment: ", "trusted comment:"), signer.publicKey))
        assertNull(Minisign.verify(data, good.replace("untrusted comment:", "comment:"), signer.publicKey))
    }

    @Test
    fun `public key parsing refuses other formats`() {
        val signer = TestSigner()
        val raw = Base64.getDecoder().decode(signer.publicKeyFile.lines()[1])

        assertArrayEquals(signer.keyId, signer.publicKey.keyId)
        assertThrows<IllegalArgumentException> { Minisign.PublicKey.parse("") }
        assertThrows<IllegalArgumentException> { Minisign.PublicKey.parse("not base64 !") }
        assertThrows<IllegalArgumentException> {
            Minisign.PublicKey.parse(Base64.getEncoder().encodeToString(raw.copyOf(raw.size - 1)))
        }
        assertThrows<IllegalArgumentException> {
            Minisign.PublicKey.parse(Base64.getEncoder().encodeToString(raw.copyOf().also { it[1] = 'D'.code.toByte() }))
        }
    }

    private fun swapAlgorithm(line: String, algorithm: String): String {
        val block = Base64.getDecoder().decode(line)
        algorithm.toByteArray(Charsets.US_ASCII).copyInto(block)
        return Base64.getEncoder().encodeToString(block)
    }
}
