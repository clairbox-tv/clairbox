package tv.clairbox.core.security

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import tv.clairbox.core.adb.AdbSession
import tv.clairbox.core.adb.shell
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Outcome of closing network ADB on a box. */
public enum class CloseOutcome {
    /** No ADB port answers any more: the box is closed. */
    CLOSED,

    /** A port still answers: the user must switch debugging off on the TV. */
    STILL_OPEN,
}

/** The report shown on the last screen; [openPorts] are the ports that still answer, in increasing order. */
public data class CloseReport(val outcome: CloseOutcome, val openPorts: List<Int>)

/**
 * Closes network ADB at the end of every session, error or not, then checks from the phone that it is really closed
 * (port of the desktop `AdbAccessCloser`). Leaving port 5555 open on a home network is how ADB botnets take over TV
 * boxes.
 *
 * @param pendingCloses when given, the box's [PendingClose] marker is removed once it is verified closed.
 * @param retryDelay pause between two probes of the ports.
 * @param attempts probes before giving up.
 */
public class AdbAccessCloser(
    private val probe: PortProbe,
    private val pendingCloses: PendingCloseStore? = null,
    private val retryDelay: Duration = 1.seconds,
    private val attempts: Int = 6,
) {
    /**
     * Closes the session [adb] with the box at [host] ([sessionPort] is the port the session used):
     *
     * 1. `settings put global adb_wifi_enabled 0` when [sdkLevel] is 0 (unknown) or 30 and up;
     * 2. `settings put global adb_enabled 0` when [turnOffDebugging], otherwise the `usb:` service, which restarts
     *    adbd without its network port;
     * 3. closes [adb], then [verify]s.
     *
     * Each step is best effort: the connection is expected to drop at some point, so errors are ignored there.
     */
    public suspend fun close(
        adb: AdbSession,
        host: String,
        sessionPort: Int,
        sdkLevel: Int,
        turnOffDebugging: Boolean,
    ): CloseReport {
        if (sdkLevel == 0 || sdkLevel >= ADB_WIFI_SDK) {
            bestEffort { adb.shell(shell("settings", "put", "global", "adb_wifi_enabled", "0")) }
        }
        if (turnOffDebugging) {
            bestEffort { adb.shell(shell("settings", "put", "global", "adb_enabled", "0")) }
        } else {
            bestEffort { adb.switchToUsb() }
        }
        adb.close()
        return verify(host, sessionPort)
    }

    /**
     * Probes [sessionPort] and the classic port 5555 until both are closed or the attempts run out. When closed, the
     * box's [PendingClose] marker is removed. Also used at launch for boxes left with a marker.
     */
    public suspend fun verify(host: String, sessionPort: Int): CloseReport {
        val ports = sortedSetOf(sessionPort, CLASSIC_PORT)
        var open = emptyList<Int>()
        repeat(attempts) { attempt ->
            if (attempt > 0) delay(retryDelay)
            open = ports.filter { probe.isOpen(host, it, PROBE_TIMEOUT) }
            if (open.isEmpty()) {
                pendingCloses?.remove(host)
                return CloseReport(CloseOutcome.CLOSED, emptyList())
            }
        }
        return CloseReport(CloseOutcome.STILL_OPEN, open)
    }

    private inline fun bestEffort(block: () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The box may drop the connection as soon as a setting is written: the probe tells the truth.
        }
    }

    public companion object {
        /** Port of legacy network ADB, always probed. */
        public const val CLASSIC_PORT: Int = 5555

        /** `adb_wifi_enabled` (wireless debugging) exists from Android 11. */
        public const val ADB_WIFI_SDK: Int = 30

        /** How long one probe waits for a connection. */
        public val PROBE_TIMEOUT: Duration = 1.seconds
    }
}
