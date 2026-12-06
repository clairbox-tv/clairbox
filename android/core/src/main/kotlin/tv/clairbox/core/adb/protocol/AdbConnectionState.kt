package tv.clairbox.core.adb.protocol

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Steps of [AdbConnection.connect], reported to the UI. */
public sealed interface AdbConnectionState {
    /** Opening the connection and authenticating with the stored key. */
    public data object Connecting : AdbConnectionState

    /** The box is showing "Allow USB debugging?" on the TV: the user must accept it with the remote. */
    public data object WaitingForApproval : AdbConnectionState

    /** Connected and authorized. */
    public data class Connected(val banner: DeviceBanner) : AdbConnectionState

    /** The attempt failed; [error] says why (refused, timed out, not approved…). */
    public data class Failed(val error: AdbException) : AdbConnectionState
}

/**
 * Time limits of an ADB session.
 *
 * @property connect opening the TCP connection.
 * @property handshake each protocol answer expected from the box before the approval prompt.
 * @property approval how long the user has to accept the prompt on the TV.
 * @property command default limit for one shell command.
 */
public data class AdbTimeouts(
    val connect: Duration = 10.seconds,
    val handshake: Duration = 10.seconds,
    val approval: Duration = 60.seconds,
    val command: Duration = 30.seconds,
)
