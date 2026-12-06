package tv.clairbox.core.catalog

import org.bouncycastle.crypto.digests.Blake2bDigest
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import java.util.Base64

/**
 * Verifies minisign signatures (https://jedisct1.github.io/minisign/): Ed25519 over the BLAKE2b-512 hash of the file
 * (`ED`, the default since minisign 0.11) or over the file itself (`Ed`, legacy), plus the signed trusted comment.
 *
 * Uses BouncyCastle's lightweight API directly (no JCA provider), so it runs on every Android version Clairbox
 * supports, including those whose platform has no Ed25519.
 */
public object Minisign {
    private const val KEY_ID_LENGTH = 8
    private const val PREFIX_LENGTH = 2
    private const val UNTRUSTED_PREFIX = "untrusted comment:"
    private const val TRUSTED_PREFIX = "trusted comment: "

    /** A minisign public key: its 8-byte [keyId] and 32-byte Ed25519 [key]. */
    public class PublicKey private constructor(keyId: ByteArray, key: ByteArray) {
        private val keyIdBytes = keyId.copyOf()
        private val keyBytes = key.copyOf()
        internal val parameters = Ed25519PublicKeyParameters(keyBytes, 0)

        /** The 8 key id bytes, as stored in key and signature files. */
        public val keyId: ByteArray get() = keyIdBytes.copyOf()

        /** The 32 bytes of the Ed25519 public key. */
        public val key: ByteArray get() = keyBytes.copyOf()

        /** The key id as minisign prints it (`6F37D278BE655AEC`): the id bytes in reverse order, upper-case hex. */
        public val keyIdHex: String get() = keyIdBytes.reversed().joinToString("") { "%02X".format(it) }

        internal fun hasKeyId(id: ByteArray): Boolean = id.contentEquals(keyIdBytes)

        override fun toString(): String = "Minisign.PublicKey($keyIdHex)"

        public companion object {
            /**
             * Parses the base64 line of a minisign `.pub` file, or the whole file.
             *
             * @throws IllegalArgumentException when it is not a minisign Ed25519 public key.
             */
            public fun parse(text: String): PublicKey {
                val line = text.lines().map { it.trim() }
                    .lastOrNull { it.isNotEmpty() && !it.startsWith(UNTRUSTED_PREFIX) }
                    ?: throw IllegalArgumentException("Empty minisign public key.")
                val bytes = Base64.getDecoder().decode(line)
                require(
                    bytes.size == PREFIX_LENGTH + KEY_ID_LENGTH + Ed25519PublicKeyParameters.KEY_SIZE &&
                        bytes[0] == 'E'.code.toByte() && bytes[1] == 'd'.code.toByte(),
                ) { "Not a minisign Ed25519 public key." }
                return PublicKey(
                    bytes.copyOfRange(PREFIX_LENGTH, PREFIX_LENGTH + KEY_ID_LENGTH),
                    bytes.copyOfRange(PREFIX_LENGTH + KEY_ID_LENGTH, bytes.size),
                )
            }
        }
    }

    /**
     * Verifies that [signatureFile] (the text of a `.minisig` file) is a valid signature of [data] by [key].
     *
     * Checks, in order: the four-line layout (untrusted comment, signature, trusted comment, global signature), the
     * algorithm (`ED` or `Ed`, nothing else), the key id, the signature of the file, then the global signature of
     * signature || trusted comment.
     *
     * @return the trusted comment when everything is valid, null otherwise.
     */
    public fun verify(data: ByteArray, signatureFile: String, key: PublicKey): String? {
        val lines = signatureFile.replace("\r", "").split('\n').filter { it.isNotEmpty() }
        if (lines.size < 4 || !lines[0].startsWith(UNTRUSTED_PREFIX) || !lines[2].startsWith(TRUSTED_PREFIX)) {
            return null
        }

        val block = decodeBase64(lines[1].trim()) ?: return null
        val globalSignature = decodeBase64(lines[3].trim()) ?: return null
        if (block.size != PREFIX_LENGTH + KEY_ID_LENGTH + Ed25519PrivateKeyParameters.SIGNATURE_SIZE ||
            globalSignature.size != Ed25519PrivateKeyParameters.SIGNATURE_SIZE
        ) {
            return null
        }

        val algorithm = String(block, 0, PREFIX_LENGTH, Charsets.US_ASCII)
        val keyId = block.copyOfRange(PREFIX_LENGTH, PREFIX_LENGTH + KEY_ID_LENGTH)
        val signature = block.copyOfRange(PREFIX_LENGTH + KEY_ID_LENGTH, block.size)
        if (!key.hasKeyId(keyId)) return null

        val message = when (algorithm) {
            "ED" -> blake2b512(data)
            "Ed" -> data
            else -> return null
        }
        if (!ed25519Verify(key, message, signature)) return null

        val comment = lines[2].substring(TRUSTED_PREFIX.length)
        if (!ed25519Verify(key, signature + comment.toByteArray(Charsets.UTF_8), globalSignature)) return null
        return comment
    }

    /** BLAKE2b with a 512-bit output, as minisign hashes files for `ED` signatures. */
    internal fun blake2b512(data: ByteArray): ByteArray {
        val digest = Blake2bDigest(512)
        digest.update(data, 0, data.size)
        val output = ByteArray(digest.digestSize)
        digest.doFinal(output, 0)
        return output
    }

    private fun ed25519Verify(key: PublicKey, message: ByteArray, signature: ByteArray): Boolean {
        val signer = Ed25519Signer()
        signer.init(false, key.parameters)
        signer.update(message, 0, message.size)
        return signer.verifySignature(signature)
    }

    private fun decodeBase64(text: String): ByteArray? =
        try {
            Base64.getDecoder().decode(text)
        } catch (e: IllegalArgumentException) {
            null
        }
}
