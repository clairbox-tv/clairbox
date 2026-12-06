package tv.clairbox.android.connect

import tv.clairbox.android.scan.BoxAddress
import tv.clairbox.core.adb.pairing.AdbPairing
import tv.clairbox.core.adb.protocol.AdbException
import tv.clairbox.core.adb.protocol.AdbKeyStore
import tv.clairbox.core.adb.protocol.AdbTimeouts

/** Pairs the phone with a box (Android 11+ wireless debugging). The real one speaks the pairing protocol; tests use a fake. */
fun interface BoxPairer {
    /**
     * Pairs with the box whose "Pair device with pairing code" window shows [address] and [code]. Returns the box's
     * wireless debugging name when it sent one.
     *
     * @throws tv.clairbox.core.adb.protocol.AdbException when the box cannot be reached or the code is wrong.
     */
    suspend fun pair(address: BoxAddress, code: String): String?
}

/** [BoxPairer] over the network with the phone's saved ADB key (the same key [AdbBoxConnector] uses). */
class AdbBoxPairer(
    private val keyStore: AdbKeyStore,
    private val timeouts: AdbTimeouts = AdbTimeouts(),
) : BoxPairer {
    override suspend fun pair(address: BoxAddress, code: String): String? =
        AdbPairing.pair(address.host, address.port, code, keyStore, timeouts).deviceGuid
}

/** Why pairing failed, in the user's terms. */
enum class PairProblem {
    /** The keys did not match: the code typed is not the one on the TV. */
    WRONG_CODE,

    /** Nothing listens on the pairing port: the "Pair device with pairing code" window is closed. */
    WINDOW_CLOSED,

    /** Wrong address, box off, or another Wi-Fi. */
    UNREACHABLE,

    /** The box stopped answering. */
    NO_ANSWER,

    /** Anything else. */
    FAILED,
    ;

    companion object {
        /** Maps any failure of a pairing attempt to the problem shown to the user. */
        fun from(error: Throwable): PairProblem = when (error) {
            is AdbException.PairingFailed -> if (error.wrongCode) WRONG_CODE else FAILED
            is AdbException.ConnectionRefused -> WINDOW_CLOSED
            is AdbException.Unreachable -> UNREACHABLE
            is AdbException.Timeout -> NO_ANSWER
            else -> FAILED
        }
    }
}
