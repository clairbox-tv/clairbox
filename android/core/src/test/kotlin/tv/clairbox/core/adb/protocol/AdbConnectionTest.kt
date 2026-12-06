package tv.clairbox.core.adb.protocol

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import tv.clairbox.core.adb.shell
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class AdbConnectionTest {
    private val fakes = ArrayList<FakeAdbd>()
    private val states = CopyOnWriteArrayList<AdbConnectionState>()

    private val fastTimeouts = AdbTimeouts(
        connect = 2.seconds,
        handshake = 2.seconds,
        approval = 400.milliseconds,
        command = 2.seconds,
    )

    @AfterEach
    fun tearDown() {
        fakes.forEach { fake ->
            fake.close()
            assertEquals(emptyList(), fake.violations.toList(), "protocol violations seen by the fake box")
        }
    }

    private fun fake(
        banner: String = "device::ro.product.model=AFTKRT;ro.build.version.sdk=28;features=shell_v2,cmd",
        maxData: Int = 4096,
        requireTls: Boolean = false,
    ) = FakeAdbd(banner, maxData, requireTls).also(fakes::add)

    private suspend fun connect(
        fake: FakeAdbd,
        keyStore: AdbKeyStore = InMemoryAdbKeyStore(sharedKey),
        timeouts: AdbTimeouts = fastTimeouts,
    ): AdbConnection = AdbConnection.connect("127.0.0.1", fake.port, keyStore, timeouts) { states += it }

    @Test
    fun `first connection sends the public key and waits for approval on the TV`() = runBlocking<Unit> {
        val box = fake()
        val keyStore = InMemoryAdbKeyStore()

        connect(box, keyStore).use { connection ->
            assertEquals("AFTKRT", connection.banner.model)
            assertEquals("28", connection.deviceProperties["ro.build.version.sdk"])
            assertEquals(setOf("shell_v2", "cmd"), connection.features)
            assertEquals(4096, connection.maxPayload)
            assertTrue(connection.isOpen)
        }

        assertEquals(1, box.publicKeyPrompts.get())
        assertEquals(1, box.signaturesRejected.get())
        assertEquals(0x01000001, box.clientVersion)
        assertEquals(256 * 1024, box.clientMaxData)
        assertEquals("host::features=shell_v2,cmd", box.clientBanner)
        assertEquals(AdbConnectionState.Connecting, states[0])
        assertEquals(AdbConnectionState.WaitingForApproval, states[1])
        assertIs<AdbConnectionState.Connected>(states[2])
        assertEquals(3, states.size)
        assertTrue(keyStore.load() != null, "the generated key is saved")
    }

    @Test
    fun `second connection with the stored key goes straight through`() = runBlocking<Unit> {
        val box = fake()
        val keyStore = InMemoryAdbKeyStore()
        connect(box, keyStore).close()
        states.clear()

        connect(box, keyStore).use { connection ->
            assertEquals("AFTKRT", connection.banner.model)
        }

        assertEquals(1, box.publicKeyPrompts.get(), "no second prompt on the TV")
        assertEquals(1, box.signaturesAccepted.get())
        assertEquals(listOf(AdbConnectionState.Connecting), states.take(1))
        assertIs<AdbConnectionState.Connected>(states[1])
        assertEquals(2, states.size)
    }

    @Test
    fun `ignored prompt times out as not approved`() = runBlocking<Unit> {
        val box = fake().apply { approval = FakeAdbd.Approval.IGNORE }

        val error = assertFailsWith<AdbException.NotApproved> { connect(box) }

        assertTrue(error.timedOut)
        assertEquals(AdbConnectionState.WaitingForApproval, states[1])
        assertEquals(AdbConnectionState.Failed(error), states.last())
    }

    @Test
    fun `refused prompt is reported as not approved`() = runBlocking<Unit> {
        val box = fake().apply { approval = FakeAdbd.Approval.REFUSE_BY_CLOSING }

        val error = assertFailsWith<AdbException.NotApproved> { connect(box) }

        assertFalse(error.timedOut)
        assertIs<AdbConnectionState.Failed>(states.last())
    }

    @Test
    fun `shell v2 returns output and exit codes`() = runBlocking<Unit> {
        val box = fake()
        box.scripts["pm list packages -d"] = FakeAdbd.Script(stdout = "package:com.a\npackage:com.b\n")
        box.scripts["pm disable-user --user 0 com.missing"] =
            FakeAdbd.Script(stderr = "Error: Unknown package: com.missing\n", exitCode = 1)

        connect(box).use { connection ->
            val listed = connection.shell(shell("pm", "list", "packages", "-d"))
            assertEquals(0, listed.exitCode)
            assertEquals("package:com.a\npackage:com.b\n", listed.output)
            assertTrue(listed.succeeded)

            val failed = connection.shell(shell("pm", "disable-user", "--user", "0", "com.missing"))
            assertEquals(1, failed.exitCode)
            assertEquals("Error: Unknown package: com.missing\n", failed.output)
            assertFalse(failed.succeeded)

            val unknown = connection.shell(shell("nope"))
            assertEquals(127, unknown.exitCode)
        }

        assertEquals("shell,v2,raw:pm list packages -d", box.openedServices[0])
        assertEquals(3, box.stdinCloses.get(), "stdin closed once per v2 command")
    }

    @Test
    fun `shell v1 is used without shell_v2 and has no exit code`() = runBlocking<Unit> {
        val box = fake(banner = "device::ro.product.model=AFTMM;ro.product.device=mantis;features=cmd")
        box.scripts["getprop ro.build.version.sdk"] = FakeAdbd.Script(stdout = "25\n", exitCode = 3)

        connect(box).use { connection ->
            val result = connection.shell(shell("getprop", "ro.build.version.sdk"))
            assertNull(result.exitCode)
            assertEquals("25\n", result.output)
            assertFalse(result.timedOut)
        }

        assertEquals(listOf("shell:getprop ro.build.version.sdk"), box.openedServices.toList())
        assertEquals(0, box.stdinCloses.get())
    }

    @Test
    fun `output larger than maxdata arrives in several WRTE`() = runBlocking<Unit> {
        val box = fake(maxData = 4096)
        val big = buildString { repeat(3000) { append("package:com.example.é$it\n") } } // ~80 KB, multi-byte chars
        box.scripts["pm list packages"] = FakeAdbd.Script(stdout = big, stderr = "warning\n", exitCode = 0)
        val bigV1 = fake(banner = "device::features=cmd", maxData = 4096)
        bigV1.scripts["pm list packages"] = FakeAdbd.Script(stdout = big)

        connect(box).use { connection ->
            val result = connection.shell(shell("pm", "list", "packages"))
            assertEquals(big + "warning\n", result.output)
            assertEquals(0, result.exitCode)
        }
        connect(bigV1).use { connection ->
            assertEquals(big, connection.shell(shell("pm", "list", "packages")).output)
        }

        assertTrue(box.writesSent.get() > 10, "expected many WRTE, got ${box.writesSent.get()}")
        assertTrue(bigV1.writesSent.get() > 10)
    }

    @Test
    fun `command timeout returns timedOut and the connection stays usable`() = runBlocking<Unit> {
        val box = fake()
        box.scripts["logcat"] = FakeAdbd.Script(hang = true)
        box.scripts["echo ok"] = FakeAdbd.Script(stdout = "ok\n")

        connect(box).use { connection ->
            val result = connection.shell(shell("logcat"), timeout = 200.milliseconds)
            assertTrue(result.timedOut)
            assertNull(result.exitCode)
            assertFalse(result.succeeded)

            val next = connection.shell(shell("echo", "ok"))
            assertEquals("ok\n", next.output)
            assertEquals(0, next.exitCode)
        }

        assertTrue(box.clientCloses.get() >= 1, "the timed out stream was closed")
        assertEquals(2, box.openedServices.size)
    }

    @Test
    fun `default command timeout comes from the timeouts`() = runBlocking<Unit> {
        val box = fake()
        box.scripts["sleep"] = FakeAdbd.Script(hang = true)

        connect(box, timeouts = fastTimeouts.copy(command = 150.milliseconds)).use { connection ->
            assertTrue(connection.shell(shell("sleep")).timedOut)
        }
    }

    @Test
    fun `box closing the socket mid-command is a lost connection`() = runBlocking<Unit> {
        val box = fake()
        box.scripts["dumpsys"] = FakeAdbd.Script(stdout = "x".repeat(20_000), dropAfterFirstChunk = true)

        connect(box).use { connection ->
            assertFailsWith<AdbException.ConnectionLost> { connection.shell(shell("dumpsys")) }
            assertFalse(connection.isOpen)
            assertFailsWith<AdbException.ConnectionLost> { connection.shell(shell("dumpsys")) }
        }
    }

    @Test
    fun `closed port is connection refused`() = runBlocking<Unit> {
        val port = ServerSocket(0).use { it.localPort }

        val error = assertFailsWith<AdbException.ConnectionRefused> {
            AdbConnection.connect("127.0.0.1", port, InMemoryAdbKeyStore(sharedKey), fastTimeouts) { states += it }
        }

        assertEquals(port, error.port)
        assertEquals(AdbConnectionState.Failed(error), states.last())
    }

    @Test
    fun `box asking for TLS without knowing the key means pairing is required`() = runBlocking<Unit> {
        val box = fake(requireTls = true)

        assertFailsWith<AdbException.PairingRequired> { connect(box) }
        assertIs<AdbConnectionState.Failed>(states.last())
        assertEquals(1, box.tlsRejections.get())
        assertEquals(listOf(sharedKey.publicKey.modulus), box.clientCertificateKeys.toList())
        assertEquals(0, box.publicKeyPrompts.get(), "no RSA prompt over TLS")
    }

    @Test
    fun `paired box connects over TLS with the stored key and runs commands`() = runBlocking<Unit> {
        val box = fake(
            banner = "device::ro.product.model=Chromecast;ro.build.version.sdk=34;features=shell_v2,cmd",
            requireTls = true,
        )
        box.knownKeys += sharedKey.publicKey.modulus // paired before
        box.scripts["getprop ro.build.version.sdk"] = FakeAdbd.Script(stdout = "34\n")
        box.scripts["cat big"] = FakeAdbd.Script(stdout = "x".repeat(20_000))

        connect(box).use { connection ->
            assertTrue(connection.isTls)
            assertEquals("Chromecast", connection.banner.model)
            val result = connection.shell(shell("getprop", "ro.build.version.sdk"))
            assertEquals("34\n", result.output)
            assertEquals(0, result.exitCode)
            assertEquals(20_000, connection.shell(shell("cat", "big")).output.length)
        }

        assertEquals(1, box.tlsSessions.get())
        assertEquals(listOf(sharedKey.publicKey.modulus), box.clientCertificateKeys.toList())
        assertEquals(0, box.publicKeyPrompts.get())
        assertEquals(0, box.signaturesAccepted.get() + box.signaturesRejected.get(), "no AUTH over TLS")
        assertEquals(listOf(AdbConnectionState.Connecting), states.take(1))
        assertIs<AdbConnectionState.Connected>(states.last())
    }

    @Test
    fun `legacy boxes never see TLS`() = runBlocking<Unit> {
        val box = fake()
        connect(box).use { connection -> assertFalse(connection.isTls) }
        assertEquals(0, box.tlsSessions.get() + box.tlsRejections.get())
    }

    @Test
    fun `switching to USB opens the usb service and the box drops the connection`() = runBlocking<Unit> {
        val box = fake()

        connect(box).use { connection ->
            val result = connection.switchToUsb()

            assertContains(box.openedServices, "usb:")
            assertEquals(1, box.usbRestarts.get())
            assertTrue(result.output.isEmpty() || result.output == "restarting in USB mode\n")
        }
    }

    @Test
    fun `close never throws and can be repeated`() = runBlocking<Unit> {
        val box = fake()
        val connection = connect(box)
        connection.close()
        connection.close()
        assertFalse(connection.isOpen)
        assertFailsWith<AdbException.ConnectionLost> { connection.shell(shell("id")) }
    }

    companion object {
        /** One key for the whole class: RSA generation is the slowest part of the tests. */
        private val sharedKey: AdbKeyPair by lazy { AdbKeyPair.generate() }
    }
}
