package tv.clairbox.core.adb.protocol

/**
 * Every failure of the ADB client, typed so the UI can show a plain explanation instead of a stack trace. Messages
 * are in English for logs; the UI maps the subtype to its own translated text.
 */
public sealed class AdbException(message: String, cause: Throwable? = null) : Exception(message, cause) {

    /** Nothing listens on the port: network debugging (ADB over network) is off on the box. */
    public class ConnectionRefused(public val host: String, public val port: Int) :
        AdbException("Connection refused by $host:$port.")

    /** The box cannot be reached: wrong address, box off, other network, or the connection attempt timed out. */
    public class Unreachable(public val host: String, public val port: Int, cause: Throwable? = null) :
        AdbException("Cannot reach $host:$port.", cause)

    /**
     * The box did not authorize this phone. [timedOut] is true when nobody answered the prompt on the TV in time,
     * false when the box refused (the user declined, or the box ended the connection while asking).
     */
    public class NotApproved(public val timedOut: Boolean) :
        AdbException(if (timedOut) "The request was not accepted on the TV in time." else "The request was refused on the TV.")

    /** The box stopped answering during [step]. */
    public class Timeout(public val step: String) : AdbException("The box did not answer in time ($step).")

    /** The box sent something this client does not understand. */
    public class ProtocolError(detail: String, cause: Throwable? = null) : AdbException(detail, cause)

    /**
     * The box speaks Android 11+ wireless debugging and does not know this phone's key: it answered A_STLS and then
     * refused our certificate, or it answered A_STLS to a client that was told not to use TLS. The phone must first be
     * paired with the code shown on the TV ([tv.clairbox.core.adb.pairing.AdbPairing]); a pairing removed on the TV
     * gives the same error.
     */
    public class PairingRequired(cause: Throwable? = null) :
        AdbException("The box requires wireless debugging pairing.", cause)

    /**
     * Pairing with a code did not complete. [wrongCode] is true when the exchange went through but the keys did not
     * match: the code typed is not the one shown on the TV (or the TV already showed a new one).
     */
    public class PairingFailed(public val wrongCode: Boolean, detail: String, cause: Throwable? = null) :
        AdbException(detail, cause)

    /** The connection dropped (box rebooted, network lost, or the connection was closed). */
    public class ConnectionLost(cause: Throwable? = null) : AdbException("The connection to the box was lost.", cause)
}
