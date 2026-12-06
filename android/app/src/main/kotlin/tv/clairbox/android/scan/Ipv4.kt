package tv.clairbox.android.scan

/** IPv4 addresses as unsigned 32-bit values held in an [Int]. Pure functions, no lookup ever. */
object Ipv4 {
    /** Smallest prefix scanned: a /16 home network is scanned as the /24 around the phone (254 addresses). */
    const val SCAN_PREFIX = 24

    /**
     * Parses a dotted IPv4 address (`192.168.1.20`). Four decimal parts of 0 to 255, without signs, spaces or leading
     * zeros (`010` is refused: some tools read it as octal). Returns null for anything else.
     */
    fun parse(text: String): Int? {
        val parts = text.split('.')
        if (parts.size != 4) return null
        var value = 0
        for (part in parts) {
            if (part.isEmpty() || part.length > 3 || part.any { it !in '0'..'9' }) return null
            if (part.length > 1 && part[0] == '0') return null
            val octet = part.toInt()
            if (octet > 255) return null
            value = (value shl 8) or octet
        }
        return value
    }

    /** Formats [address] as `a.b.c.d`. */
    fun format(address: Int): String =
        "${(address ushr 24) and 0xff}.${(address ushr 16) and 0xff}.${(address ushr 8) and 0xff}.${address and 0xff}"

    /** The first octet. */
    fun firstOctet(address: Int): Int = (address ushr 24) and 0xff

    /**
     * The addresses to scan for a phone at [address] on a network of [prefixLength] bits: every host of the network,
     * narrowed to the /24 around the phone when the network is larger, without the network and broadcast addresses
     * and without the phone itself. Empty for /31, /32 and invalid prefixes.
     */
    fun scanRange(address: Int, prefixLength: Int): List<String> {
        if (prefixLength !in 0..32) return emptyList()
        val prefix = maxOf(prefixLength, SCAN_PREFIX)
        if (prefix > 30) return emptyList()
        val mask = if (prefix == 0) 0 else (-1 shl (32 - prefix))
        val network = address and mask
        val size = 1 shl (32 - prefix)
        val hosts = ArrayList<String>(size - 2)
        for (offset in 1 until size - 1) {
            val host = network + offset
            if (host != address) hosts += format(host)
        }
        return hosts
    }

    /** `192.168.1.0/24`: the network actually scanned, for the screen. */
    fun scannedNetwork(address: Int, prefixLength: Int): String {
        val prefix = maxOf(prefixLength.coerceIn(0, 32), SCAN_PREFIX)
        val mask = if (prefix == 0) 0 else (-1 shl (32 - prefix))
        return "${format(address and mask)}/$prefix"
    }
}
