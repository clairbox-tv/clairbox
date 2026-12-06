package tv.clairbox.core.adb.pairing

/**
 * An address as the TV's "Wireless debugging" screens show it: an IPv4 address and a port, both required (the port is
 * random, never 5555).
 */
public data class WirelessAddress(val host: String, val port: Int) {
    /** `192.168.1.20:37123`. */
    override fun toString(): String = "$host:$port"
}

/**
 * Reads what the user copies from the TV for wireless debugging (Android 11+): the "IP address & Port" lines of the
 * Wireless debugging screen and of its "Pair device with pairing code" dialog, and the 6-digit code. Lenient about
 * what people type (spaces, a comma for a dot), strict about the result. Discovery over mDNS
 * (`_adb-tls-pairing._tcp`, `_adb-tls-connect._tcp`) is left to the app.
 */
public object WirelessDebuggingHints {
    /**
     * Parses `192.168.1.20:37123`. Spaces around the parts and commas instead of dots are accepted; anything else
     * (no port, a port outside 1–65535, octets above 255, leading zeros, a host name) gives null.
     */
    public fun parseAddress(text: String): WirelessAddress? {
        val cleaned = text.trim().replace(',', '.').filterNot { it == ' ' }
        val colon = cleaned.lastIndexOf(':')
        if (colon <= 0 || colon == cleaned.length - 1) return null
        val host = parseIpv4(cleaned.substring(0, colon)) ?: return null
        val portText = cleaned.substring(colon + 1)
        if (portText.length > MAX_PORT_DIGITS || portText.any { it !in '0'..'9' }) return null
        val port = portText.toInt()
        if (port !in 1..MAX_PORT) return null
        return WirelessAddress(host, port)
    }

    /**
     * Normalizes a pairing code: the 6 digits once spaces and dashes are removed (`123 456` → `123456`), or null when
     * that is not exactly 6 ASCII digits.
     */
    public fun parseCode(text: String): String? {
        val digits = text.filterNot { it == ' ' || it == '-' || it == ' ' || it == ' ' }
        if (digits.length != AdbPairing.CODE_LENGTH || digits.any { it !in '0'..'9' }) return null
        return digits
    }

    private fun parseIpv4(text: String): String? {
        val parts = text.split('.')
        if (parts.size != 4) return null
        for (part in parts) {
            if (part.isEmpty() || part.length > 3 || part.any { it !in '0'..'9' }) return null
            if (part.length > 1 && part[0] == '0') return null
            if (part.toInt() > 255) return null
        }
        return parts.joinToString(".")
    }

    private const val MAX_PORT = 65535
    private const val MAX_PORT_DIGITS = 5
}
