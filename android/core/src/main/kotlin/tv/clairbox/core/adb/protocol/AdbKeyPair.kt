package tv.clairbox.core.adb.protocol

import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.Signature
import java.security.interfaces.RSAPrivateCrtKey
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.RSAKeyGenParameterSpec
import java.security.spec.RSAPublicKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * The RSA 2048 key this phone uses to authenticate to boxes. The same key must be kept and reused (see
 * [AdbKeyStore]): a box only remembers "Always allow from this computer" for a given public key.
 */
public class AdbKeyPair private constructor(
    public val privateKey: RSAPrivateKey,
    public val publicKey: RSAPublicKey,
) {
    /** The private key, PKCS#8 encoded, for storage. */
    public fun privateKeyPkcs8(): ByteArray = privateKey.encoded

    /** The public key, X.509 (SubjectPublicKeyInfo) encoded, for storage. */
    public fun publicKeyX509(): ByteArray = publicKey.encoded

    /** The public key in the 524-byte format adbd stores in `adb_keys` (see [encodeAndroidPublicKey]). */
    public fun androidPublicKey(): ByteArray = encodeAndroidPublicKey(publicKey)

    /**
     * The public key line adb stores in `adb_keys`: base64 of [androidPublicKey], a space and the key name. Sent as
     * is in pairing (PeerInfo), and with a trailing NUL in AUTH RSAPUBLICKEY.
     */
    public fun publicKeyLine(): String = Base64.getEncoder().encodeToString(androidPublicKey()) + " " + KEY_NAME

    /** Payload of AUTH RSAPUBLICKEY: [publicKeyLine] and a NUL byte. */
    internal fun authPublicKeyPayload(): ByteArray = publicKeyLine().toByteArray(Charsets.US_ASCII) + 0.toByte()

    /**
     * Signs an AUTH token the way adbd checks it: the 20 token bytes are treated as an already computed SHA-1
     * digest, so the result is the PKCS#1 v1.5 signature of `DigestInfo(SHA-1) || token`.
     */
    internal fun signToken(token: ByteArray): ByteArray {
        require(token.size == AdbProtocol.AUTH_TOKEN_SIZE) { "AUTH token must be ${AdbProtocol.AUTH_TOKEN_SIZE} bytes." }
        val signature = Signature.getInstance("NONEwithRSA")
        signature.initSign(privateKey)
        signature.update(SHA1_DIGEST_INFO_PREFIX + token)
        return signature.sign()
    }

    override fun equals(other: Any?): Boolean =
        other is AdbKeyPair && other.publicKey.modulus == publicKey.modulus &&
            other.publicKey.publicExponent == publicKey.publicExponent

    override fun hashCode(): Int = publicKey.modulus.hashCode()

    override fun toString(): String = "AdbKeyPair(RSA ${publicKey.modulus.bitLength()})"

    public companion object {
        /** Key size adbd expects. */
        public const val KEY_BITS: Int = 2048

        /** Size of the Android public key struct: 4 + 4 + 256 + 256 + 4 bytes. */
        public const val ANDROID_PUBLIC_KEY_SIZE: Int = 524

        /** Name sent after the public key; the TV may show it in its prompt. */
        public const val KEY_NAME: String = "clairbox@android"

        private const val MODULUS_WORDS = KEY_BITS / 32
        private const val MODULUS_BYTES = KEY_BITS / 8
        private val TWO_POW_32: BigInteger = BigInteger.ONE.shiftLeft(32)

        /** ASN.1 DigestInfo header for SHA-1, the prefix of the signed data. */
        internal val SHA1_DIGEST_INFO_PREFIX: ByteArray = byteArrayOf(
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14,
        )

        /** Generates a new RSA 2048 key with exponent 65537. Slow (tens to hundreds of ms): call off the UI thread. */
        public fun generate(random: SecureRandom = SecureRandom()): AdbKeyPair {
            val generator = KeyPairGenerator.getInstance("RSA")
            generator.initialize(RSAKeyGenParameterSpec(KEY_BITS, RSAKeyGenParameterSpec.F4), random)
            val pair = generator.generateKeyPair()
            return AdbKeyPair(pair.private as RSAPrivateKey, pair.public as RSAPublicKey)
        }

        /**
         * Rebuilds a key from the bytes of [privateKeyPkcs8] and [publicKeyX509].
         *
         * @throws IllegalArgumentException when the bytes are not a matching RSA 2048 key pair.
         */
        public fun fromEncoded(privateKeyPkcs8: ByteArray, publicKeyX509: ByteArray): AdbKeyPair {
            val factory = KeyFactory.getInstance("RSA")
            val (privateKey, publicKey) = try {
                factory.generatePrivate(PKCS8EncodedKeySpec(privateKeyPkcs8)) to
                    factory.generatePublic(X509EncodedKeySpec(publicKeyX509))
            } catch (e: GeneralSecurityException) {
                throw IllegalArgumentException("Not an RSA key pair.", e)
            }
            require(privateKey is RSAPrivateKey && publicKey is RSAPublicKey) { "Not an RSA key pair." }
            require(publicKey.modulus.bitLength() == KEY_BITS) { "ADB keys must be RSA $KEY_BITS." }
            require(privateKey.modulus == publicKey.modulus) { "Private and public keys do not match." }
            if (privateKey is RSAPrivateCrtKey) {
                require(privateKey.publicExponent == publicKey.publicExponent) { "Private and public keys do not match." }
            }
            return AdbKeyPair(privateKey, publicKey)
        }

        /**
         * Encodes [key] as adbd's `RSAPublicKey` struct, all fields little-endian 32-bit words:
         * `len` (64), `n0inv` (−1/n mod 2³²), `n[64]`, `rr[64]` (2⁴⁰⁹⁶ mod n), `exponent`.
         */
        public fun encodeAndroidPublicKey(key: RSAPublicKey): ByteArray {
            val n = key.modulus
            require(n.bitLength() == KEY_BITS) { "ADB keys must be RSA $KEY_BITS." }
            require(key.publicExponent.bitLength() <= 32) { "Public exponent does not fit in 32 bits." }
            val n0inv = TWO_POW_32.subtract(n.mod(TWO_POW_32).modInverse(TWO_POW_32)).mod(TWO_POW_32)
            val rr = BigInteger.ONE.shiftLeft(2 * KEY_BITS).mod(n)
            return ByteBuffer.allocate(ANDROID_PUBLIC_KEY_SIZE).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(MODULUS_WORDS)
                .putInt(n0inv.toInt())
                .put(toLittleEndian(n, MODULUS_BYTES))
                .put(toLittleEndian(rr, MODULUS_BYTES))
                .putInt(key.publicExponent.toInt())
                .array()
        }

        /**
         * Decodes adbd's `RSAPublicKey` struct and checks that its precomputed `n0inv` and `rr` match the modulus.
         *
         * @throws IllegalArgumentException when the bytes are not a valid key.
         */
        public fun decodeAndroidPublicKey(bytes: ByteArray): RSAPublicKey {
            require(bytes.size == ANDROID_PUBLIC_KEY_SIZE) { "Android public key must be $ANDROID_PUBLIC_KEY_SIZE bytes." }
            // Absolute reads only: ByteBuffer.position(Int) has no ByteBuffer-returning overload before Android 9.
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            require(buffer.getInt(0) == MODULUS_WORDS) { "Android public key must hold $MODULUS_WORDS words." }
            val n = fromLittleEndian(bytes.copyOfRange(8, 8 + MODULUS_BYTES))
            val e = BigInteger.valueOf(buffer.getInt(ANDROID_PUBLIC_KEY_SIZE - 4).toLong() and 0xffffffffL)
            // n0inv and rr are checked below, by re-encoding.
            require(n.bitLength() == KEY_BITS && n.testBit(0)) { "Invalid modulus." }
            val key = KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(n, e)) as RSAPublicKey
            require(encodeAndroidPublicKey(key).contentEquals(bytes)) { "Inconsistent n0inv or rr." }
            return key
        }

        private fun toLittleEndian(value: BigInteger, size: Int): ByteArray {
            val bigEndian = value.toByteArray() // may carry a leading sign byte
            val result = ByteArray(size)
            for (i in 0 until minOf(size, bigEndian.size)) {
                result[i] = bigEndian[bigEndian.size - 1 - i]
            }
            return result
        }

        private fun fromLittleEndian(bytes: ByteArray): BigInteger = BigInteger(1, bytes.reversedArray())
    }
}

/**
 * Where the phone's ADB key is kept between sessions. The app persists it (encrypted storage); tests use
 * [InMemoryAdbKeyStore].
 */
public interface AdbKeyStore {
    /** The saved key, or null when none was saved yet. */
    public fun load(): AdbKeyPair?

    /** Saves [keyPair], replacing any previous key. */
    public fun save(keyPair: AdbKeyPair)
}

/** An [AdbKeyStore] that only lives as long as the process. */
public class InMemoryAdbKeyStore(initial: AdbKeyPair? = null) : AdbKeyStore {
    @Volatile
    private var keyPair: AdbKeyPair? = initial

    override fun load(): AdbKeyPair? = keyPair

    override fun save(keyPair: AdbKeyPair) {
        this.keyPair = keyPair
    }
}

/** Returns the saved key, or generates, saves and returns a new one. Blocking (key generation). */
public fun AdbKeyStore.loadOrCreate(): AdbKeyPair = load() ?: AdbKeyPair.generate().also(::save)
