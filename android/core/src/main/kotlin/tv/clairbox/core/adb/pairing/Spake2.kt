package tv.clairbox.core.adb.pairing

import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * SPAKE2 over edwards25519, bit-for-bit as BoringSSL's `SPAKE2_*` functions (`crypto/curve25519/spake25519.cc`), which
 * is what adb and adbd use for pairing. One instance runs one exchange: [generateMessage], then [processMessage].
 *
 * BoringSSL's details reproduced here:
 * - the private scalar is 64 random bytes reduced modulo the group order L, then multiplied by 8;
 * - the password scalar is SHA-512(password) reduced modulo L, then made a multiple of 8 by adding L, 2L and 4L
 *   depending on its low bits (the "password scalar hack" that fixed a missing cofactor multiplication);
 * - alice masks with M and unmasks with N, bob the opposite; M and N are BoringSSL's points, see [M] and [N];
 * - the key is SHA-512 over length-prefixed (64-bit little-endian) fields: alice's name, bob's name, alice's message,
 *   bob's message, the shared point, and the full SHA-512 of the password.
 *
 * @param role [Role.ALICE] for the pairing client, [Role.BOB] for the device.
 * @param myName this side's name, bytes as given (adb includes the trailing NUL).
 * @param theirName the other side's name.
 */
internal class Spake2(
    private val role: Role,
    myName: ByteArray,
    theirName: ByteArray,
) {
    /** The two roles; the client of a pairing is alice. */
    enum class Role { ALICE, BOB }

    private val myName = myName.copyOf()
    private val theirName = theirName.copyOf()
    private var privateScalar: BigInteger? = null
    private var passwordScalar: BigInteger? = null
    private var passwordHash: ByteArray? = null
    private var myMessage: ByteArray? = null
    private var finished = false

    /**
     * Computes this side's 32-byte message for [password].
     *
     * @param random source of the 64 bytes of the private scalar; tests pass fixed bytes through [privateSeed].
     * @param privateSeed when given, used instead of 64 random bytes (test vectors only).
     */
    fun generateMessage(
        password: ByteArray,
        random: SecureRandom = SecureRandom(),
        privateSeed: ByteArray? = null,
    ): ByteArray {
        check(myMessage == null) { "The message was already generated." }
        val seed = privateSeed?.copyOf() ?: ByteArray(SEED_SIZE).also(random::nextBytes)
        require(seed.size == SEED_SIZE) { "The private seed is $SEED_SIZE bytes." }

        // x25519_sc_reduce, then left_shift_3.
        val private = Edwards25519.fromLittleEndian(seed).mod(Edwards25519.L).shiftLeft(3)
        seed.fill(0)

        val hash = MessageDigest.getInstance("SHA-512").digest(password)
        var scalar = Edwards25519.fromLittleEndian(hash).mod(Edwards25519.L)
        // The password scalar hack: add L, 2L, 4L to clear the three low bits, looking at the updated value each time.
        var order = Edwards25519.L
        for (bit in 0..2) {
            if (scalar.testBit(bit)) scalar = scalar.add(order)
            order = order.shiftLeft(1)
        }
        check(scalar.mod(EIGHT).signum() == 0)

        val mask = Edwards25519.multiply(scalar, if (role == Role.ALICE) M else N)
        val message = Edwards25519.encode(Edwards25519.add(Edwards25519.multiplyBase(private), mask))
        privateScalar = private
        passwordScalar = scalar
        passwordHash = hash
        myMessage = message
        return message.copyOf()
    }

    /**
     * Processes the other side's 32-byte message and returns the 64-byte shared key. Both sides get the same key only
     * when they used the same password and names.
     *
     * @throws IllegalArgumentException when [theirMessage] is not 32 bytes or not a curve point (BoringSSL fails then).
     */
    fun processMessage(theirMessage: ByteArray): ByteArray {
        val mine = checkNotNull(myMessage) { "generateMessage must come first." }
        check(!finished) { "The key was already computed." }
        require(theirMessage.size == MESSAGE_SIZE) { "A SPAKE2 message is $MESSAGE_SIZE bytes." }
        val theirPoint = requireNotNull(Edwards25519.decode(theirMessage)) { "The SPAKE2 message is not a curve point." }

        val peersMask = Edwards25519.multiply(checkNotNull(passwordScalar), if (role == Role.ALICE) N else M)
        val shared = Edwards25519.multiply(checkNotNull(privateScalar), Edwards25519.subtract(theirPoint, peersMask))
        val sha = MessageDigest.getInstance("SHA-512")
        if (role == Role.ALICE) {
            sha.updateWithLength(myName)
            sha.updateWithLength(theirName)
            sha.updateWithLength(mine)
            sha.updateWithLength(theirMessage)
        } else {
            sha.updateWithLength(theirName)
            sha.updateWithLength(myName)
            sha.updateWithLength(theirMessage)
            sha.updateWithLength(mine)
        }
        sha.updateWithLength(Edwards25519.encode(shared))
        sha.updateWithLength(checkNotNull(passwordHash))
        finished = true
        privateScalar = null
        passwordScalar = null
        return sha.digest()
    }

    private fun MessageDigest.updateWithLength(data: ByteArray) {
        var length = data.size.toLong()
        val prefix = ByteArray(8)
        for (i in 0 until 8) {
            prefix[i] = (length and 0xff).toByte()
            length = length ushr 8
        }
        update(prefix)
        update(data)
    }

    companion object {
        /** Size of a SPAKE2 message (an encoded point). */
        const val MESSAGE_SIZE: Int = 32

        /** Size of the shared key (a SHA-512 digest). */
        const val KEY_SIZE: Int = 64

        private const val SEED_SIZE = 64
        private val EIGHT: BigInteger = BigInteger.valueOf(8)

        /**
         * BoringSSL's point M (`kSpakeMSmallPrecomp`): the first valid point found by hashing
         * "edwards25519 point generation seed (M)" with SHA-256, repeatedly. Its encoding is given in BoringSSL's source.
         */
        val M: Edwards25519.Point = decodeConstant("5ada7e4bf6ddd9adb6626d32131c6b5c51a1e347a3478f53cfcf441b88eed12e")

        /** BoringSSL's point N (`kSpakeNSmallPrecomp`), from "edwards25519 point generation seed (N)". */
        val N: Edwards25519.Point = decodeConstant("10e3df0ae37d8e7a99b5fe74b44672103dbddcbd06af680d71329a11693bc778")

        private fun decodeConstant(hex: String): Edwards25519.Point {
            val bytes = ByteArray(hex.length / 2) { hex.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
            return checkNotNull(Edwards25519.decode(bytes)) { "Invalid SPAKE2 constant." }
        }
    }
}
