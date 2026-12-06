package tv.clairbox.android.connect

import tv.clairbox.core.adb.protocol.AdbException

/** What the user can do about a failed connection. */
enum class ConnectAction {
    /** Try the same box again. */
    RETRY,

    /** Go back to the guide that turns debugging on. */
    OPEN_GUIDE,

    /** Choose another box or type another address. */
    CHANGE_ADDRESS,

    /** Pair the phone with the code shown on the TV (Android 11+ wireless debugging). */
    PAIR_WITH_CODE,
}

/**
 * Why the phone could not connect to a box, in the user's terms. The screen shows a title, an explanation and
 * [actions] for each one; [primaryAction] is the suggested one.
 */
enum class ConnectProblem(val actions: List<ConnectAction>) {
    /** Nothing listens on the port: network debugging is off on the box. */
    DEBUGGING_OFF(listOf(ConnectAction.OPEN_GUIDE, ConnectAction.RETRY)),

    /** Wrong address, box off, or the phone is on another network. */
    UNREACHABLE(listOf(ConnectAction.RETRY, ConnectAction.CHANGE_ADDRESS)),

    /** Nobody accepted the request on the TV in time. */
    NOT_ACCEPTED_IN_TIME(listOf(ConnectAction.RETRY)),

    /** The request was refused on the TV. */
    REFUSED_ON_TV(listOf(ConnectAction.RETRY)),

    /** Android 11+ wireless debugging: the box does not know this phone yet, it must be paired with a code. */
    PAIRING_REQUIRED(listOf(ConnectAction.PAIR_WITH_CODE, ConnectAction.CHANGE_ADDRESS)),

    /** The box stopped answering during the handshake. */
    NO_ANSWER(listOf(ConnectAction.RETRY, ConnectAction.CHANGE_ADDRESS)),

    /** The box answered something unexpected (often another service on that port). */
    UNEXPECTED_ANSWER(listOf(ConnectAction.RETRY, ConnectAction.CHANGE_ADDRESS)),

    /** The connection dropped (box restarted, Wi-Fi lost). */
    CONNECTION_LOST(listOf(ConnectAction.RETRY)),

    /** Anything else. */
    UNKNOWN(listOf(ConnectAction.RETRY, ConnectAction.CHANGE_ADDRESS)),
    ;

    val primaryAction: ConnectAction get() = actions.first()

    companion object {
        /** Maps any failure of a connection attempt to the problem shown to the user. */
        fun from(error: Throwable): ConnectProblem = when (error) {
            is AdbException.ConnectionRefused -> DEBUGGING_OFF
            is AdbException.Unreachable -> UNREACHABLE
            is AdbException.NotApproved -> if (error.timedOut) NOT_ACCEPTED_IN_TIME else REFUSED_ON_TV
            is AdbException.PairingRequired -> PAIRING_REQUIRED
            is AdbException.Timeout -> NO_ANSWER
            is AdbException.ProtocolError -> UNEXPECTED_ANSWER
            is AdbException.ConnectionLost -> CONNECTION_LOST
            else -> UNKNOWN
        }
    }
}
