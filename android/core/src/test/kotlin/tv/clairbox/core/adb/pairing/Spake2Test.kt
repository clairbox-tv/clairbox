package tv.clairbox.core.adb.pairing

import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * SPAKE2 and the curve under it.
 *
 * BoringSSL publishes no fixed SPAKE2 vectors ("TODO(agl): add tests with fixed vectors" in spake25519_test.cc), so:
 * - the points M and N and integer scalar multiplication are checked against BoringSSL's own precomputed tables
 *   (`kSpakeMSmallPrecomp`, `kSpakeNSmallPrecomp`), copied from its source;
 * - full exchanges are checked against vectors made with an independent Python implementation (affine formulas of
 *   ed25519.py, the reference BoringSSL used for its tables), which also reproduces those tables;
 * - BoringSSL's own round-trip tests (same password agrees, wrong password, wrong names, corrupted message) are ported.
 */
class Spake2Test {
    @Test
    fun `base point has its standard encoding and order L`() {
        assertEquals(
            "5866666666666666666666666666666666666666666666666666666666666666",
            hex(Edwards25519.encode(Edwards25519.BASE)),
        )
        assertEquals(Edwards25519.IDENTITY, Edwards25519.multiplyBase(Edwards25519.L))
        assertEquals(Edwards25519.BASE, Edwards25519.multiplyBase(Edwards25519.L.add(BigInteger.ONE)))
    }

    @Test
    fun `M and N are the first points found from BoringSSL's seeds`() {
        assertEquals(Spake2.M, genpoint("edwards25519 point generation seed (M)"))
        assertEquals(Spake2.N, genpoint("edwards25519 point generation seed (N)"))
        // They are not in the prime-order subgroup: this is why BoringSSL's password scalar hack matters.
        assertTrue(Edwards25519.multiply(Edwards25519.L, Spake2.M) != Edwards25519.IDENTITY)
        assertTrue(Edwards25519.multiply(Edwards25519.L, Spake2.N) != Edwards25519.IDENTITY)
        assertEquals(Edwards25519.IDENTITY, Edwards25519.multiply(Edwards25519.L.shiftLeft(3), Spake2.M))
    }

    @Test
    fun `multiples of M and N match BoringSSL's precomputed tables`() {
        val tables = javaClass.getResource("/spake2/boringssl_precomp_tables.txt")!!.readText().lines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .associate { line -> line.substringBefore(' ') to unhex(line.substringAfter(' ')) }
        for ((name, point) in listOf("M" to Spake2.M, "N" to Spake2.N)) {
            val table = tables.getValue(name)
            assertEquals(15 * 64, table.size)
            for (i in 1..15) {
                var k = BigInteger.ZERO
                for (bit in 0..3) if ((i shr bit) and 1 == 1) k = k.setBit(64 * bit)
                val expected = Edwards25519.affine(
                    Edwards25519.fromLittleEndian(table.copyOfRange((i - 1) * 64, (i - 1) * 64 + 32)),
                    Edwards25519.fromLittleEndian(table.copyOfRange((i - 1) * 64 + 32, i * 64)),
                )
                assertEquals(expected, Edwards25519.multiply(k, point), "$name table entry $i")
            }
        }
    }

    @Test
    fun `decoding refuses y values that are not on the curve and round-trips the others`() {
        val notOnCurve = ByteArray(32).also { it[0] = 2 } // y = 2 has no x
        assertNull(Edwards25519.decode(notOnCurve))
        val random = SecureRandom()
        repeat(10) {
            val point = Edwards25519.multiplyBase(BigInteger(250, random))
            val encoded = Edwards25519.encode(point)
            assertEquals(point, assertNotNull(Edwards25519.decode(encoded)))
        }
    }

    @Test
    fun `exchanges match the reference vectors`() {
        for (vector in VECTORS) {
            val alice = Spake2(Spake2.Role.ALICE, unhex(vector.aliceName), unhex(vector.bobName))
            val bob = Spake2(Spake2.Role.BOB, unhex(vector.bobName), unhex(vector.aliceName))
            val aliceMessage = alice.generateMessage(unhex(vector.password), privateSeed = unhex(vector.aliceSeed))
            val bobMessage = bob.generateMessage(unhex(vector.password), privateSeed = unhex(vector.bobSeed))
            assertEquals(vector.aliceMessage, hex(aliceMessage))
            assertEquals(vector.bobMessage, hex(bobMessage))
            assertEquals(vector.key, hex(alice.processMessage(bobMessage)))
            assertEquals(vector.key, hex(bob.processMessage(aliceMessage)))
        }
        // The vectors cover the three branches of the password scalar hack.
        val lowBits = VECTORS.map { vector ->
            Edwards25519.fromLittleEndian(MessageDigest.getInstance("SHA-512").digest(unhex(vector.password)))
                .mod(Edwards25519.L).toInt() and 7
        }.toSet()
        assertEquals(setOf(7, 1, 4), lowBits)
    }

    @Test
    fun `same password agrees`() {
        repeat(20) {
            val (a, b) = run("password", "password")
            assertContentEquals(a, b)
            assertEquals(Spake2.KEY_SIZE, a.size)
        }
    }

    @Test
    fun `wrong password disagrees`() {
        repeat(20) {
            val (a, b) = run("password", "passw0rd")
            assertFalse(a.contentEquals(b))
        }
    }

    @Test
    fun `wrong names disagree`() {
        val alice = Spake2(Spake2.Role.ALICE, "alice".toByteArray(), "bob".toByteArray())
        val bob = Spake2(Spake2.Role.BOB, "bob".toByteArray(), "charlie".toByteArray())
        val a = alice.generateMessage("password".toByteArray())
        val b = bob.generateMessage("password".toByteArray())
        assertFalse(alice.processMessage(b).contentEquals(bob.processMessage(a)))
    }

    @Test
    fun `corrupted messages never agree`() {
        for (bit in 0 until 8 * Spake2.MESSAGE_SIZE) {
            val alice = Spake2(Spake2.Role.ALICE, "alice".toByteArray(), "bob".toByteArray())
            val bob = Spake2(Spake2.Role.BOB, "bob".toByteArray(), "alice".toByteArray())
            val a = alice.generateMessage("password".toByteArray())
            val b = bob.generateMessage("password".toByteArray())
            a[bit / 8] = (a[bit / 8].toInt() xor (1 shl (bit % 8))).toByte()
            val bobKey = runCatching { bob.processMessage(a) }.getOrNull() ?: continue // not a point: refused
            assertFalse(alice.processMessage(b).contentEquals(bobKey), "bit $bit")
        }
    }

    @Test
    fun `misuse is refused`() {
        val alice = Spake2(Spake2.Role.ALICE, "a".toByteArray(), "b".toByteArray())
        assertFailsWith<IllegalStateException> { alice.processMessage(ByteArray(32)) }
        alice.generateMessage("x".toByteArray())
        assertFailsWith<IllegalStateException> { alice.generateMessage("x".toByteArray()) }
        assertFailsWith<IllegalArgumentException> { alice.processMessage(ByteArray(31)) }
    }

    private fun run(alicePassword: String, bobPassword: String): Pair<ByteArray, ByteArray> {
        val alice = Spake2(Spake2.Role.ALICE, "alice".toByteArray(), "bob".toByteArray())
        val bob = Spake2(Spake2.Role.BOB, "bob".toByteArray(), "alice".toByteArray())
        val a = alice.generateMessage(alicePassword.toByteArray())
        val b = bob.generateMessage(bobPassword.toByteArray())
        return alice.processMessage(b) to bob.processMessage(a)
    }

    /** BoringSSL's `genpoint`: SHA-256 of the seed, then SHA-256 again until the bytes decode to a point. */
    private fun genpoint(seed: String): Edwards25519.Point {
        val sha = MessageDigest.getInstance("SHA-256")
        var v = sha.digest(seed.toByteArray(Charsets.US_ASCII))
        while (true) {
            Edwards25519.decode(v)?.let { return it }
            v = sha.digest(v)
        }
    }

    private class Vector(
        val password: String,
        val aliceName: String,
        val bobName: String,
        val aliceSeed: String,
        val bobSeed: String,
        val aliceMessage: String,
        val bobMessage: String,
        val key: String,
    )

    private companion object {
        fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

        fun unhex(text: String): ByteArray = ByteArray(text.length / 2) { text.substring(2 * it, 2 * it + 2).toInt(16).toByte() }

        /**
         * Made by the independent Python implementation. Seeds are SHA-512("a1"), SHA-512("b1")…; the passwords of the
         * last two are like adb's: 6 digits and 64 bytes standing for the TLS exported keying material, with adb's
         * names (NUL included).
         */
        val VECTORS = listOf(
            Vector(
                password = "70617373776f7264",
                aliceName = "616c696365",
                bobName = "626f62",
                aliceSeed = "4f2430a7ae267fd4f37ed3f20b8c677c59dee284d45d1b062751c421c9d5e41e" +
                    "3e666848d2781a594a38caa60ea6323dc9f723ed49906f8dc57ebe9c9d66339c",
                bobSeed = "3d7e851b031e23173b21f97b5d149d46b293d6d90182ed5eb615472c03103398" +
                    "cc40e1ae5f07f623e0c61fd0fa591178cff1c90579587a9de7c7876fccabee66",
                aliceMessage = "46dcb29334d639338c074b3788cd0ab9b1aaa55f1056419eec5f0da926a7da31",
                bobMessage = "91fe0f4807c0d5cc70fc80b1275f81fd0893257b2e653e94c7c113c18139c25d",
                key = "61d3621c27b47020112486e550ff74b91f2e4a1f306646245845dc14b8806d43" +
                    "082379e979fab7429149cfaf7439eb048359481743afa65ba9803212d82db0a4",
            ),
            Vector(
                password = "3132333435366cec6e4fa5db16628271f1e8e0ccd1740586bd9311117c735bede6fed4436b5f2b58742b" +
                    "6845b3b4882fb05bf121546af9ca013630830f5f94316d0ac9cb1835",
                aliceName = "616462207061697220636c69656e7400",
                bobName = "61646220706169722073657276657200",
                aliceSeed = "8f147362a08f8946902188aa7e24ddd2839c3d85e2c4956ac13f1cf9842cdb92" +
                    "4ae07fb7b40bd291c46125f7199acf0ce8b2c3065ec85a70e2cdc8b340997bc5",
                bobSeed = "ea2622898bce0c10b8f21de6fa00d096627d67ca298c649bd41f7e168a9a3dc8" +
                    "2af330afbfea68bd8ff96e16875282990cc630004bff1e7afa29913619aa6c51",
                aliceMessage = "c71335c159a4a428b92c4028cac555dedca88ff677e3068f5109af4ab6a5e248",
                bobMessage = "4e3ed8b6f9073aa2b37e0d718828fa3da84439a188c8f432bc9173992a329615",
                key = "15f5dc50601e18ff7a6fbea4c1d81fa655dc75138fbbd512f2cb9e7bb4625639" +
                    "4948b32674a1283e60ff72879db2f425dcc4906cc3319e17f24bedcbf22b83f5",
            ),
            Vector(
                password = "363534333231c49fb773cd2df8e5b3a83439a2e3c64db28155dade8c0182590f20997a682be33045ba70" +
                    "a3d2f881a63424088ae8ea5cd2cc22e479be0e6782261b4ba8daf2f2",
                aliceName = "616462207061697220636c69656e7400",
                bobName = "61646220706169722073657276657200",
                aliceSeed = "493090c578a275fbcca622915f9c4ed820da1de0f03cacab6329ced71b069287" +
                    "777046856ae09141595a3c9406ff5dc690f77acf5e3194d30cdcfa8373f6c0bc",
                bobSeed = "cb6a2bcbaa8da6f4fbbc004136f8b673834436bcb061c9d353f11b875bc9e50d" +
                    "1bfbdd06974bc63a7c65f9f34a633c4bf9c14b0911853ab2f1b5f7c16854818e",
                aliceMessage = "ac491aa7e04d7c6d4cd4471444cb216d15678450693641b3f0383cfff8668f73",
                bobMessage = "d05da1e7df095329356500afad1a47523d95ebfc91ed89e5567abe3553c884da",
                key = "38495ffdd774da4632ad490bbe30e51f0c68efd0d4676c3b5307d7c795a419ba" +
                    "66456a064b856a9f757caa6b2ab347b130e410ef2f983ba974631ee9d32d7e2f",
            ),
        )
    }
}
