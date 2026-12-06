package tv.clairbox.core.security

import kotlinx.coroutines.test.runTest
import tv.clairbox.core.testing.FakeBox
import tv.clairbox.core.testing.FakePortProbe
import java.net.ServerSocket
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

class AdbAccessCloserTest {
    private val box = FakeBox()

    @Test
    fun `turns off wireless and debugging, then verifies closed`() = runTest {
        val probe = FakePortProbe { _, _, _ -> false }
        val closer = AdbAccessCloser(probe, retryDelay = Duration.ZERO)

        val report = closer.close(box, HOST, 37099, sdkLevel = 34, turnOffDebugging = true)

        assertEquals(CloseOutcome.CLOSED, report.outcome)
        assertEquals(
            listOf(listOf("settings", "put", "global", "adb_wifi_enabled", "0"), listOf("settings", "put", "global", "adb_enabled", "0")),
            box.commands,
        )
        assertEquals(listOf("settings put global adb_wifi_enabled 0", "settings put global adb_enabled 0", "close"), box.events)
        assertEquals(2, probe.calls) // session port + 5555, closed at the first attempt
    }

    @Test
    fun `uses USB mode when debugging stays on and skips the wifi setting before Android 11`() = runTest {
        val closer = AdbAccessCloser(FakePortProbe { _, _, _ -> false }, retryDelay = Duration.ZERO)

        closer.close(box, HOST, 5555, sdkLevel = 28, turnOffDebugging = false)

        assertEquals(listOf("usb:", "close"), box.events)
    }

    @Test
    fun `unknown SDK level writes the wifi setting`() = runTest {
        val closer = AdbAccessCloser(FakePortProbe { _, _, _ -> false }, retryDelay = Duration.ZERO)

        closer.close(box, HOST, 5555, sdkLevel = 0, turnOffDebugging = false)

        assertEquals(listOf("settings put global adb_wifi_enabled 0", "usb:", "close"), box.events)
    }

    @Test
    fun `a connection that drops while closing still ends verified`() = runTest {
        box.dropOn = "settings put global adb_enabled"
        val closer = AdbAccessCloser(FakePortProbe { _, _, _ -> false }, retryDelay = Duration.ZERO)

        val report = closer.close(box, HOST, 5555, sdkLevel = 34, turnOffDebugging = true)

        assertEquals(CloseOutcome.CLOSED, report.outcome)
        assertTrue(box.closed)
    }

    @Test
    fun `waits for the port to close`() = runTest {
        // Port 5555 still answers for the first two attempts (adbd restarting), then closes.
        val probe = FakePortProbe { _, port, call -> port == 5555 && call <= 4 }
        val closer = AdbAccessCloser(probe, retryDelay = Duration.ZERO)

        assertEquals(CloseOutcome.CLOSED, closer.verify(HOST, 37099).outcome)
        assertEquals(6, probe.calls)
    }

    @Test
    fun `reports ports still open and keeps the pending marker`() = runTest {
        val markers = MemoryPendingCloseStore()
        markers.put(PendingClose(HOST, 5555, 28, "abc123", Instant.EPOCH))
        val probe = FakePortProbe { _, port, _ -> port == 5555 }
        val closer = AdbAccessCloser(probe, markers, retryDelay = Duration.ZERO, attempts = 3)

        val report = closer.verify(HOST, 37099)

        assertEquals(CloseOutcome.STILL_OPEN, report.outcome)
        assertEquals(listOf(5555), report.openPorts)
        assertEquals(6, probe.calls)
        assertEquals(listOf(HOST), markers.all().map { it.host })
    }

    @Test
    fun `closing removes the pending marker of that box only`() = runTest {
        val markers = MemoryPendingCloseStore()
        markers.put(PendingClose(HOST, 5555, 34, "abc123", Instant.EPOCH))
        markers.put(PendingClose("192.168.1.51", 5555, 30, null, Instant.EPOCH))
        val closer = AdbAccessCloser(FakePortProbe { _, _, _ -> false }, markers, retryDelay = Duration.ZERO)

        closer.close(box, HOST, 5555, sdkLevel = 34, turnOffDebugging = false)

        assertEquals(listOf("192.168.1.51"), markers.all().map { it.host })
    }

    @Test
    fun `TCP probe sees an open port, then a closed one`() = runTest {
        val probe = TcpPortProbe()
        val server = ServerSocket(0)
        val port = server.localPort

        assertTrue(probe.isOpen("127.0.0.1", port, 500.milliseconds))
        server.close()
        assertFalse(probe.isOpen("127.0.0.1", port, 500.milliseconds))
    }

    private companion object {
        const val HOST = "192.168.1.50"
    }
}
