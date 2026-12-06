package tv.clairbox.core.adb.pairing

import org.bouncycastle.crypto.InvalidCipherTextException
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.engines.AESEngine
import org.bouncycastle.crypto.generators.HKDFBytesGenerator
import org.bouncycastle.crypto.modes.GCMBlockCipher
import org.bouncycastle.crypto.params.AEADParameters
import org.bouncycastle.crypto.params.HKDFParameters
import org.bouncycastle.crypto.params.KeyParameter

/**
 * The cipher of AOSP's `pairing_auth/aes_128_gcm.cpp`, keyed by the SPAKE2 key:
 *
 * - key = HKDF-SHA256(ikm = SPAKE2 key, no salt, info = "adb pairing_auth aes-128-gcm key", 16 bytes);
 * - AES-128-GCM, 16-byte tag appended, no associated data;
 * - nonce = 12 bytes, the first 8 holding a message counter in little-endian order (one counter per direction,
 *   starting at 0), the last 4 zero.
 */
internal class PairingCipher(keyMaterial: ByteArray) {
    private val key: ByteArray = deriveKey(keyMaterial)
    private var encryptCounter = 0L
    private var decryptCounter = 0L

    /** Encrypts the next outgoing message. */
    fun encrypt(plain: ByteArray): ByteArray = run(forEncryption = true, plain, nonce(encryptCounter++))

    /**
     * Decrypts the next incoming message.
     *
     * @throws InvalidCipherTextException when the tag does not match: the two sides do not share the key (wrong code).
     */
    fun decrypt(sealed: ByteArray): ByteArray = run(forEncryption = false, sealed, nonce(decryptCounter++))

    private fun run(forEncryption: Boolean, input: ByteArray, nonce: ByteArray): ByteArray {
        val gcm = GCMBlockCipher.newInstance(AESEngine.newInstance())
        gcm.init(forEncryption, AEADParameters(KeyParameter(key), TAG_BITS, nonce))
        val out = ByteArray(gcm.getOutputSize(input.size))
        val written = gcm.processBytes(input, 0, input.size, out, 0)
        val total = written + gcm.doFinal(out, written)
        return if (total == out.size) out else out.copyOf(total)
    }

    private fun nonce(counter: Long): ByteArray {
        val nonce = ByteArray(NONCE_SIZE)
        var value = counter
        for (i in 0 until 8) {
            nonce[i] = (value and 0xff).toByte()
            value = value ushr 8
        }
        return nonce
    }

    companion object {
        /** HKDF info, without a trailing NUL (AOSP passes `sizeof(info) - 1`). */
        val HKDF_INFO: ByteArray = "adb pairing_auth aes-128-gcm key".toByteArray(Charsets.US_ASCII)

        /** AES-128 key size. */
        const val KEY_SIZE: Int = 16

        /** GCM tag added to each message. */
        const val TAG_SIZE: Int = 16

        private const val TAG_BITS = TAG_SIZE * 8
        private const val NONCE_SIZE = 12

        /** HKDF-SHA256 of the SPAKE2 key, as in AOSP. */
        fun deriveKey(keyMaterial: ByteArray): ByteArray {
            require(keyMaterial.isNotEmpty()) { "No key material." }
            val hkdf = HKDFBytesGenerator(SHA256Digest())
            hkdf.init(HKDFParameters(keyMaterial, null, HKDF_INFO))
            return ByteArray(KEY_SIZE).also { hkdf.generateBytes(it, 0, it.size) }
        }
    }
}
