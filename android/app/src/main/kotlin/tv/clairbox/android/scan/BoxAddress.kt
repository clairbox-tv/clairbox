package tv.clairbox.android.scan

/** Where a box listens: an IPv4 address and the ADB port (5555 for network debugging). */
data class BoxAddress(val host: String, val port: Int = DEFAULT_PORT) {
    /** `192.168.1.20`, or `192.168.1.20:37099` when the port is not the default one. */
    val label: String get() = if (port == DEFAULT_PORT) host else "$host:$port"

    /** Name of the session, as the core expects it (`host:port`). */
    val serial: String get() = "$host:$port"

    companion object {
        const val DEFAULT_PORT = 5555
    }
}

/** Why a typed address was refused. */
enum class AddressError {
    /** Nothing typed. */
    EMPTY,

    /** Not an IPv4 address a box can have on a home network. */
    INVALID_ADDRESS,

    /** The part after `:` is not a port from 1 to 65535. */
    INVALID_PORT,
}

/** The outcome of [AddressParser.parse]. */
sealed interface AddressParseResult {
    data class Valid(val address: BoxAddress) : AddressParseResult

    data class Invalid(val error: AddressError) : AddressParseResult
}

/** Reads the address the user types: `IPv4` or `IPv4:port`, as the TV shows it. */
object AddressParser {
    fun parse(input: String): AddressParseResult {
        val text = input.trim()
        if (text.isEmpty()) return AddressParseResult.Invalid(AddressError.EMPTY)

        val colon = text.indexOf(':')
        val hostText = if (colon < 0) text else text.substring(0, colon)
        val portText = if (colon < 0) null else text.substring(colon + 1)

        val host = Ipv4.parse(hostText) ?: return AddressParseResult.Invalid(AddressError.INVALID_ADDRESS)
        val first = Ipv4.firstOctet(host)
        // 0.x (this network), 127.x (this phone), 224 and up (multicast, reserved, broadcast): never a box.
        if (first == 0 || first == 127 || first >= 224) return AddressParseResult.Invalid(AddressError.INVALID_ADDRESS)

        val port = when {
            portText == null -> BoxAddress.DEFAULT_PORT
            portText.isEmpty() || portText.length > 5 || portText.any { it !in '0'..'9' } ->
                return AddressParseResult.Invalid(AddressError.INVALID_PORT)
            else -> portText.toInt()
        }
        if (port !in 1..65535) return AddressParseResult.Invalid(AddressError.INVALID_PORT)
        return AddressParseResult.Valid(BoxAddress(Ipv4.format(host), port))
    }
}
