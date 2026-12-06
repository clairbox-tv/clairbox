package tv.clairbox.android.connect

import tv.clairbox.android.scan.BoxAddress
import tv.clairbox.core.adb.AdbSession
import tv.clairbox.core.adb.protocol.AdbConnection
import tv.clairbox.core.adb.protocol.AdbConnectionState
import tv.clairbox.core.adb.protocol.AdbKeyStore
import tv.clairbox.core.adb.protocol.AdbTimeouts

/** An authenticated session with a box. */
class ConnectedBox(val address: BoxAddress, val session: AdbSession)

/** Opens ADB sessions. The real one speaks the ADB protocol; tests use a fake. */
fun interface BoxConnector {
    /**
     * Connects to [address]. [onApprovalNeeded] is called (on any thread) when the TV shows "Allow USB debugging?".
     *
     * @throws tv.clairbox.core.adb.protocol.AdbException when the box cannot be reached or does not allow the phone.
     */
    suspend fun connect(address: BoxAddress, onApprovalNeeded: () -> Unit): ConnectedBox
}

/** [BoxConnector] over the network with the phone's saved ADB key. */
class AdbBoxConnector(
    private val keyStore: AdbKeyStore,
    private val timeouts: AdbTimeouts = AdbTimeouts(),
) : BoxConnector {
    override suspend fun connect(address: BoxAddress, onApprovalNeeded: () -> Unit): ConnectedBox {
        val connection = AdbConnection.connect(
            host = address.host,
            port = address.port,
            keyStore = keyStore,
            timeouts = timeouts,
            onState = { state -> if (state == AdbConnectionState.WaitingForApproval) onApprovalNeeded() },
        )
        return ConnectedBox(address, connection)
    }

    companion object {
        /** Seconds the user has to accept on the TV ([AdbTimeouts.approval]). */
        val APPROVAL_SECONDS: Int = AdbTimeouts().approval.inWholeSeconds.toInt()
    }
}
