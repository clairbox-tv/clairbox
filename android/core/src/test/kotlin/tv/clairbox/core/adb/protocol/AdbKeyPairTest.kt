package tv.clairbox.core.adb.protocol

import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPublicKey
import java.util.Base64
import javax.crypto.Cipher
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class AdbKeyPairTest {
    private val key = sharedKey

    @Test
    fun `android public key round trip with n0inv and rr checked independently`() {
        val bytes = key.androidPublicKey()
        assertEquals(524, bytes.size)

        val decoded = FakeAdbd.decodeAndroidKey(bytes)
        val n = key.publicKey.modulus
        val twoPow32 = BigInteger.ONE.shiftLeft(32)
        assertEquals(64, decoded.words)
        assertEquals(n, decoded.modulus)
        assertEquals(65537L, decoded.exponent)
        // n0inv * n ≡ -1 (mod 2^32)
        assertEquals(twoPow32 - BigInteger.ONE, n.multiply(BigInteger.valueOf(decoded.n0inv)).mod(twoPow32))
        // rr = (2^2048)^2 mod n, computed another way
        val r = BigInteger.TWO.pow(2048).mod(n)
        assertEquals(r.multiply(r).mod(n), decoded.rr)

        val back = AdbKeyPair.decodeAndroidPublicKey(bytes)
        assertEquals(key.publicKey.modulus, back.modulus)
        assertEquals(key.publicKey.publicExponent, back.publicExponent)
    }

    @Test
    fun `decoding rejects a key with a wrong precomputed value`() {
        val bytes = key.androidPublicKey()
        bytes[5] = (bytes[5] + 1).toByte() // inside n0inv
        assertFailsWith<IllegalArgumentException> { AdbKeyPair.decodeAndroidPublicKey(bytes) }
        assertFailsWith<IllegalArgumentException> { AdbKeyPair.decodeAndroidPublicKey(ByteArray(100)) }
    }

    @Test
    fun `auth public key payload is base64, name and NUL`() {
        val payload = key.authPublicKeyPayload()
        assertEquals(0, payload.last().toInt())
        val text = String(payload, 0, payload.size - 1, Charsets.US_ASCII)
        assertTrue(text.endsWith(" clairbox@android"))
        assertContentEquals(key.androidPublicKey(), Base64.getDecoder().decode(text.substringBefore(' ')))
        assertEquals(key.publicKey.modulus, FakeAdbd.parsePublicKeyPayload(payload))
    }

    @Test
    fun `token signature is PKCS1 v1_5 over the SHA-1 DigestInfo of the raw token`() {
        val token = ByteArray(20) { it.toByte() }
        val signature = key.signToken(token)

        assertTrue(FakeAdbd.verifySignature(key.publicKey.modulus, token, signature))
        assertTrue(!FakeAdbd.verifySignature(key.publicKey.modulus, ByteArray(20), signature))

        // Same bytes as the other classic approach: RSA "encryption" with the private key (deterministic padding).
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, key.privateKey)
        assertContentEquals(cipher.doFinal(AdbKeyPair.SHA1_DIGEST_INFO_PREFIX + token), signature)

        assertFailsWith<IllegalArgumentException> { key.signToken(ByteArray(19)) }
    }

    @Test
    fun `export and import keep the same key`() {
        val restored = AdbKeyPair.fromEncoded(key.privateKeyPkcs8(), key.publicKeyX509())
        assertEquals(key, restored)
        assertContentEquals(key.androidPublicKey(), restored.androidPublicKey())
        val token = ByteArray(20) { (it * 7).toByte() }
        assertContentEquals(key.signToken(token), restored.signToken(token))
    }

    @Test
    fun `import rejects mismatched or wrong-size keys`() {
        val other = AdbKeyPair.generate()
        assertFailsWith<IllegalArgumentException> {
            AdbKeyPair.fromEncoded(key.privateKeyPkcs8(), other.publicKeyX509())
        }
        assertFailsWith<IllegalArgumentException> { AdbKeyPair.fromEncoded(ByteArray(10), ByteArray(10)) }

        val small = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair()
        assertFailsWith<IllegalArgumentException> {
            AdbKeyPair.fromEncoded(small.private.encoded, small.public.encoded)
        }
        assertFailsWith<IllegalArgumentException> {
            AdbKeyPair.encodeAndroidPublicKey(small.public as RSAPublicKey)
        }
        assertNotEquals(key, other)
    }

    @Test
    fun `key store keeps the key between sessions`() {
        val store = InMemoryAdbKeyStore()
        assertNull(store.load())
        val created = store.loadOrCreate()
        assertSame(created, store.load())
        assertSame(created, store.loadOrCreate())
    }

    companion object {
        private val sharedKey: AdbKeyPair by lazy { AdbKeyPair.generate() }
    }
}
