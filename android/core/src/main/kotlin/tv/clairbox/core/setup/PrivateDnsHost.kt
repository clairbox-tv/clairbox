package tv.clairbox.core.setup

import tv.clairbox.core.adb.ShellToken
import java.net.IDN

/** Why a typed private DNS host name was refused. */
public enum class PrivateDnsHostError {
    /** Nothing typed yet. */
    EMPTY,

    /** An IP address: Android's private DNS needs the provider's DNS-over-TLS host name. */
    IP_ADDRESS,

    /** More than a host name: spaces, a scheme (https://), a path, a port, credentials or a query. */
    NOT_JUST_A_NAME,

    /** A character a host name cannot have (accents that do not convert, symbols, underscores...). */
    BAD_CHARACTERS,

    /** Not a valid DNS name: no dot, an empty or too long part, a hyphen at an edge, or over 253 characters. */
    BAD_SHAPE,
}

/** The outcome of [PrivateDnsHost.parse]: a [Valid] host or the [Invalid] reason. */
public sealed interface PrivateDnsHostResult {
    /** [host] is the lower-case ASCII name (an international name comes out as punycode). */
    public data class Valid(val host: ShellToken) : PrivateDnsHostResult

    /** Refused, with the reason to show. */
    public data class Invalid(val error: PrivateDnsHostError) : PrivateDnsHostResult
}

/**
 * Validates the DNS-over-TLS host name a user types for a custom private DNS (the same field as "Private DNS provider
 * hostname" in Android's settings). The value only leaves here as a [ShellToken]. Port of the desktop `PrivateDnsHost`.
 */
public object PrivateDnsHost {
    public const val MAX_LENGTH: Int = 253
    public const val MAX_LABEL_LENGTH: Int = 63

    /** Characters that mean the text is more than a name: a scheme, a path, a port, credentials, a query. */
    private val STRUCTURE = charArrayOf(':', '/', '\\', '?', '#', '@', '[', ']')
    private val LABEL = Regex("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$")
    private val IPV4 = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")
    private val IPV6 = Regex("""^[0-9A-Fa-f]{0,4}(:[0-9A-Fa-f]{0,4}){2,7}(:\d{1,3}(\.\d{1,3}){3})?(%\w+)?$""")

    /** Checks the text. Surrounding blanks (a pasted newline) are ignored; anything else is judged as typed. */
    public fun parse(input: String?): PrivateDnsHostResult {
        val text = input?.trim().orEmpty()
        if (text.isEmpty()) return invalid(PrivateDnsHostError.EMPTY)

        if (text.any { it.isWhitespace() || it.isISOControl() } || text.indexOfAny(STRUCTURE) >= 0) {
            // "[::1]" and "::1" are addresses, so they get the clearer message.
            return invalid(if (isAddress(text)) PrivateDnsHostError.IP_ADDRESS else PrivateDnsHostError.NOT_JUST_A_NAME)
        }
        if (isAddress(text)) return invalid(PrivateDnsHostError.IP_ADDRESS)

        var ascii = text
        if (text.any { it.code > 127 }) {
            ascii = try {
                IDN.toASCII(text, IDN.USE_STD3_ASCII_RULES)
            } catch (_: IllegalArgumentException) {
                return invalid(PrivateDnsHostError.BAD_CHARACTERS)
            }
        }

        ascii = ascii.lowercase()
        if (ascii.any { !(it in 'a'..'z' || it in '0'..'9' || it == '-' || it == '.') }) {
            return invalid(PrivateDnsHostError.BAD_CHARACTERS)
        }

        val labels = ascii.split('.')
        if (labels.last().isNotEmpty() && labels.last().all { it in '0'..'9' }) {
            // 1.1.1.1, 999.1.1.1, 123: numbers, not a name with a real suffix.
            return invalid(PrivateDnsHostError.IP_ADDRESS)
        }
        if (ascii.length > MAX_LENGTH || labels.size < 2 || labels.any { !LABEL.matches(it) }) {
            return invalid(PrivateDnsHostError.BAD_SHAPE)
        }
        return PrivateDnsHostResult.Valid(ShellToken.of(ascii))
    }

    /** The normalized host name, or null when the text is not a valid one. */
    public fun normalize(input: String?): String? = (parse(input) as? PrivateDnsHostResult.Valid)?.host?.value

    /** An IPv4 or IPv6 literal, possibly in brackets. Never resolves anything. */
    private fun isAddress(text: String): Boolean {
        val bare = text.trim('[', ']')
        return IPV4.matches(bare) && bare.split('.').all { it.toInt() <= 255 } ||
            (bare.count { it == ':' } >= 2 && IPV6.matches(bare))
    }

    private fun invalid(error: PrivateDnsHostError) = PrivateDnsHostResult.Invalid(error)
}
