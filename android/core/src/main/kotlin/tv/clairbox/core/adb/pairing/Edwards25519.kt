package tv.clairbox.core.adb.pairing

import java.math.BigInteger

/**
 * The twisted Edwards curve edwards25519 (−x² + y² = 1 + d·x²·y² over GF(2²⁵⁵ − 19)), with exactly the group operations
 * BoringSSL's SPAKE2 uses: point addition, subtraction, multiplication by any 256-bit integer (not reduced modulo the
 * group order, so points of small order behave as in BoringSSL), and the standard 32-byte encoding.
 *
 * Written with [BigInteger] in extended coordinates (X:Y:Z:T, x = X/Z, y = Y/Z, xy = T/Z). It is not constant time:
 * it only runs once per pairing, on a code that is valid for a single attempt, so a timing side channel has nothing
 * durable to leak. Not for general use.
 */
internal object Edwards25519 {
    // BigInteger.TWO needs Android 13.
    private val TWO: BigInteger = BigInteger.valueOf(2)

    /** The field prime 2²⁵⁵ − 19. */
    val P: BigInteger = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))

    /** Order of the prime-order subgroup: 2²⁵² + 27742317777372353535851937790883648493. */
    val L: BigInteger = BigInteger.ONE.shiftLeft(252).add(BigInteger("27742317777372353535851937790883648493"))

    /** d = −121665/121666. */
    private val D: BigInteger = BigInteger.valueOf(-121665).multiply(inverse(BigInteger.valueOf(121666))).mod(P)
    private val D2: BigInteger = D.shiftLeft(1).mod(P)

    /** √−1 = 2^((p−1)/4). */
    private val SQRT_M1: BigInteger = TWO.modPow(P.subtract(BigInteger.ONE).shiftRight(2), P)

    /** The neutral element (0, 1). */
    val IDENTITY: Point = Point(BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO)

    /** The standard base point B, y = 4/5, x even. */
    val BASE: Point = run {
        val y = BigInteger.valueOf(4).multiply(inverse(BigInteger.valueOf(5))).mod(P)
        val x = recoverX(y, sign = 0) ?: error("Invalid base point")
        affine(x, y)
    }

    /** A point in extended coordinates. Equality is equality of the group elements. */
    class Point(val x: BigInteger, val y: BigInteger, val z: BigInteger, val t: BigInteger) {
        override fun equals(other: Any?): Boolean =
            other is Point &&
                x.multiply(other.z).mod(P) == other.x.multiply(z).mod(P) &&
                y.multiply(other.z).mod(P) == other.y.multiply(z).mod(P)

        override fun hashCode(): Int = encode(this).contentHashCode()

        override fun toString(): String = "Point(${encode(this).joinToString("") { "%02x".format(it) }})"
    }

    /** The point (x, y), both already reduced. */
    fun affine(x: BigInteger, y: BigInteger): Point = Point(x, y, BigInteger.ONE, x.multiply(y).mod(P))

    /** a + b ("add-2008-hwcd-3", complete for a = −1). */
    fun add(a: Point, b: Point): Point {
        val aa = a.y.subtract(a.x).multiply(b.y.subtract(b.x)).mod(P)
        val bb = a.y.add(a.x).multiply(b.y.add(b.x)).mod(P)
        val cc = a.t.multiply(D2).multiply(b.t).mod(P)
        val dd = a.z.shiftLeft(1).multiply(b.z).mod(P)
        val e = bb.subtract(aa)
        val f = dd.subtract(cc)
        val g = dd.add(cc)
        val h = bb.add(aa)
        return Point(e.multiply(f).mod(P), g.multiply(h).mod(P), f.multiply(g).mod(P), e.multiply(h).mod(P))
    }

    /** −a. */
    fun negate(a: Point): Point = Point(P.subtract(a.x).mod(P), a.y, a.z, P.subtract(a.t).mod(P))

    /** a − b. */
    fun subtract(a: Point, b: Point): Point = add(a, negate(b))

    /**
     * k·a for any non-negative integer [k] below 2²⁵⁶, as a plain integer multiple (no reduction of [k]): BoringSSL's
     * `x25519_ge_scalarmult` and `x25519_ge_scalarmult_small_precomp` compute the same.
     */
    fun multiply(k: BigInteger, a: Point): Point {
        require(k.signum() >= 0 && k.bitLength() <= 256) { "Scalar out of range." }
        var r0 = IDENTITY
        var r1 = a
        // Montgomery ladder over all 256 bits: same sequence of operations for every scalar of this size.
        for (i in 255 downTo 0) {
            if (k.testBit(i)) {
                r0 = add(r0, r1)
                r1 = add(r1, r1)
            } else {
                r1 = add(r0, r1)
                r0 = add(r0, r0)
            }
        }
        return r0
    }

    /** k·B for the base point B. */
    fun multiplyBase(k: BigInteger): Point = multiply(k, BASE)

    /** The 32-byte encoding: y little-endian, with the low bit of x in the top bit. */
    fun encode(a: Point): ByteArray {
        val zInv = inverse(a.z)
        val x = a.x.multiply(zInv).mod(P)
        val y = a.y.multiply(zInv).mod(P)
        val out = toLittleEndian32(y)
        if (x.testBit(0)) out[31] = (out[31].toInt() or 0x80).toByte()
        return out
    }

    /**
     * Decodes 32 bytes the way BoringSSL's `x25519_ge_frombytes_vartime` does: the top bit is the sign of x, y is taken
     * modulo p, and x = 0 keeps its sign bit ignored. Returns null when y is not the coordinate of a curve point.
     */
    fun decode(bytes: ByteArray): Point? {
        require(bytes.size == 32) { "An encoded point is 32 bytes." }
        val sign = (bytes[31].toInt() shr 7) and 1
        val raw = bytes.copyOf()
        raw[31] = (raw[31].toInt() and 0x7f).toByte()
        val y = fromLittleEndian(raw).mod(P)
        val x = recoverX(y, sign) ?: return null
        return affine(x, y)
    }

    /** x with x² = (y² − 1)/(d·y² + 1) and the low bit [sign] (except for x = 0), or null when there is none. */
    private fun recoverX(y: BigInteger, sign: Int): BigInteger? {
        val y2 = y.multiply(y).mod(P)
        val u = y2.subtract(BigInteger.ONE).mod(P)
        val v = D.multiply(y2).add(BigInteger.ONE).mod(P)
        // x = u·v³·(u·v⁷)^((p−5)/8)
        val v3 = v.modPow(BigInteger.valueOf(3), P)
        val v7 = v.modPow(BigInteger.valueOf(7), P)
        var x = u.multiply(v3).multiply(u.multiply(v7).mod(P).modPow(P.subtract(BigInteger.valueOf(5)).shiftRight(3), P)).mod(P)
        val vx2 = v.multiply(x).multiply(x).mod(P)
        when {
            vx2 == u -> Unit
            vx2 == P.subtract(u).mod(P) -> x = x.multiply(SQRT_M1).mod(P)
            else -> return null
        }
        if (x.testBit(0) != (sign == 1)) x = P.subtract(x).mod(P)
        return x
    }

    private fun inverse(value: BigInteger): BigInteger = value.modPow(P.subtract(TWO), P)

    /** [value] (0 ≤ value < 2²⁵⁶) as 32 little-endian bytes. */
    fun toLittleEndian32(value: BigInteger): ByteArray {
        require(value.signum() >= 0 && value.bitLength() <= 256) { "Value out of range." }
        val bigEndian = value.toByteArray()
        val out = ByteArray(32)
        for (i in 0 until minOf(32, bigEndian.size)) out[i] = bigEndian[bigEndian.size - 1 - i]
        return out
    }

    /** Unsigned little-endian integer. */
    fun fromLittleEndian(bytes: ByteArray): BigInteger = BigInteger(1, bytes.reversedArray())
}
