package tv.clairbox.android

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import tv.clairbox.android.connect.BoxConnector
import tv.clairbox.android.connect.BoxPairer
import tv.clairbox.android.connect.PairProblem
import tv.clairbox.android.connect.ConnectAction
import tv.clairbox.android.connect.ConnectProblem
import tv.clairbox.android.connect.ConnectedBox
import tv.clairbox.android.data.CatalogLoad
import tv.clairbox.android.data.CatalogSource
import tv.clairbox.android.data.MemoryAppSettings
import tv.clairbox.android.scan.AddressError
import tv.clairbox.android.scan.BoxAddress
import tv.clairbox.android.scan.FakeProbe
import tv.clairbox.android.scan.Ipv4
import tv.clairbox.android.scan.LocalIpv4
import tv.clairbox.core.adb.AdbSession
import tv.clairbox.core.adb.ShellResult
import tv.clairbox.core.adb.ShellToken
import tv.clairbox.core.adb.protocol.AdbException
import tv.clairbox.core.catalog.Catalog
import tv.clairbox.core.catalog.CatalogEdition
import tv.clairbox.core.devices.DeviceFamily
import tv.clairbox.core.recipes.MemoryJournalStore
import tv.clairbox.core.security.CloseOutcome
import tv.clairbox.core.security.MemoryPendingCloseStore
import tv.clairbox.core.security.PendingClose
import tv.clairbox.core.setup.CustomPrivateDns
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class ClairboxViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val settings = MemoryAppSettings()
    private val pending = MemoryPendingCloseStore()
    private val box = FakeSession()

    /** Port 5555 answers on .20 until access is closed. */
    private var boxOpen = true
    private var connectError: Exception? = null
    private var connections = 0
    private val connectedTo = ArrayList<BoxAddress>()

    /** Pairing: the code the fake box shows, the attempts seen, and an error to throw instead. */
    private val tvCode = "482913"
    private val pairings = ArrayList<Pair<BoxAddress, String>>()
    private var pairError: Exception? = null

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.model(
        catalog: CatalogLoad = CatalogLoad.Loaded(EMPTY_CATALOG, 7),
    ): ClairboxViewModel {
        val deps = AppDependencies(
            edition = CatalogEdition.PLAY,
            catalogSource = object : CatalogSource {
                override suspend fun load(): CatalogLoad = catalog
            },
            connector = object : BoxConnector {
                override suspend fun connect(address: BoxAddress, onApprovalNeeded: () -> Unit): ConnectedBox {
                    connections++
                    connectedTo += address
                    connectError?.let { throw it }
                    return ConnectedBox(address, box)
                }
            },
            pairer = object : BoxPairer {
                override suspend fun pair(address: BoxAddress, code: String): String {
                    pairings += address to code
                    pairError?.let { throw it }
                    if (code != tvCode) throw AdbException.PairingFailed(wrongCode = true, detail = "wrong")
                    return "adb-FAKE-123"
                }
            },
            probe = FakeProbe { host, port, _ -> boxOpen && host == "192.168.1.20" && port == 5555 },
            network = { LocalIpv4(Ipv4.parse("192.168.1.10")!!, 24) },
            journal = MemoryJournalStore(),
            pendingCloses = pending,
            settings = settings,
            apkInstaller = null,
            appScope = CoroutineScope(dispatcher),
        )
        val model = ClairboxViewModel(deps)
        advanceUntilIdle()
        return model
    }

    @Test
    fun `the welcome is shown until it is accepted once`() = runTest(dispatcher) {
        val model = model()
        assertEquals(Screen.WELCOME, model.state.value.screen)
        assertEquals(7, model.state.value.catalogVersion)

        model.acceptWelcome()

        assertEquals(Screen.PREPARE, model.state.value.screen)
        assertTrue(settings.welcomeAccepted)
        assertEquals(Screen.PREPARE, model().state.value.screen)
    }

    @Test
    fun `a box left open last time is offered first`() = runTest(dispatcher) {
        settings.welcomeAccepted = true
        pending.put(PendingClose("192.168.1.20", 5555, 28, null, Instant.EPOCH))

        val model = model()
        assertEquals(Screen.PENDING, model.state.value.screen)

        boxOpen = false
        model.closePendingBoxes()
        advanceUntilIdle()

        assertEquals(PendingStatus.CLOSED, model.state.value.pending!!.boxes.single().status)
        assertTrue(model.state.value.pending!!.finished)
        assertTrue(pending.all().isEmpty())
        model.leavePending()
        assertEquals(Screen.PREPARE, model.state.value.screen)
    }

    @Test
    fun `a box left open and still open is connected to and closed`() = runTest(dispatcher) {
        settings.welcomeAccepted = true
        pending.put(PendingClose("192.168.1.20", 5555, 28, null, Instant.EPOCH))
        box.onSwitchOff = { boxOpen = false }
        val model = model()

        model.closePendingBoxes()
        advanceUntilIdle()

        assertEquals(1, connections)
        assertEquals(PendingStatus.CLOSED, model.state.value.pending!!.boxes.single().status)
        assertTrue("settings put global adb_enabled 0" in box.commands)
    }

    @Test
    fun `ready leads to the scan, which lists the boxes found`() = runTest(dispatcher) {
        settings.welcomeAccepted = true
        val model = model()
        model.chooseKind(DeviceKind.GOOGLE_TV)
        model.boxIsReady()
        advanceUntilIdle()

        val state = model.state.value
        assertEquals(Screen.FIND, state.screen)
        assertEquals(ScanStatus.DONE, state.scan.status)
        assertEquals(listOf(BoxAddress("192.168.1.20")), state.scan.found.map { it.address })
        assertEquals("192.168.1.0/24", state.scan.network)
        assertEquals(253, state.scan.total)

        model.back()
        assertEquals(Screen.PREPARE, model.state.value.screen)
    }

    @Test
    fun `a wrong typed address is explained and nothing connects`() = runTest(dispatcher) {
        settings.welcomeAccepted = true
        val model = model()
        model.boxIsReady()
        advanceUntilIdle()

        model.updateManualAddress("192.168.1.300")
        model.connectManual()

        assertEquals(AddressError.INVALID_ADDRESS, model.state.value.manualError)
        assertEquals(Screen.FIND, model.state.value.screen)
        assertEquals(0, connections)
    }

    @Test
    fun `debugging off is explained and leads back to the guide`() = runTest(dispatcher) {
        settings.welcomeAccepted = true
        connectError = AdbException.ConnectionRefused("192.168.1.20", 5555)
        val model = model()

        model.connectTo(BoxAddress("192.168.1.20"))
        advanceUntilIdle()

        assertEquals(Screen.CONNECT, model.state.value.screen)
        assertEquals(ConnectState.Failed(ConnectProblem.DEBUGGING_OFF), model.state.value.connect)
        assertTrue(pending.all().isEmpty())

        model.onConnectAction(ConnectAction.OPEN_GUIDE)
        assertEquals(Screen.PREPARE, model.state.value.screen)
    }

    @Test
    fun `a box asking for pairing leads to the code form, then pairs and connects`() = runTest(dispatcher) {
        settings.welcomeAccepted = true
        connectError = AdbException.PairingRequired()
        val model = model()
        model.connectTo(BoxAddress("192.168.1.20", 41005))
        advanceUntilIdle()
        assertEquals(ConnectState.Failed(ConnectProblem.PAIRING_REQUIRED), model.state.value.connect)

        model.onConnectAction(ConnectAction.PAIR_WITH_CODE)
        var state = model.state.value
        assertEquals(Screen.PAIR, state.screen)
        assertEquals("192.168.1.20:", state.pair.pairingAddress)
        assertEquals("192.168.1.20:41005", state.pair.connectionAddress)

        model.updatePairingAddress("192.168.1.20:37123")
        model.updatePairingCode("482 913")
        connectError = null
        model.pairAndConnect()
        advanceUntilIdle()

        assertEquals(listOf(BoxAddress("192.168.1.20", 37123) to "482913"), pairings)
        state = model.state.value
        assertEquals(BoxAddress("192.168.1.20", 41005), connectedTo.last())
        assertEquals(Screen.BOX, state.screen)
        assertEquals("", state.pair.code)
        assertFalse(state.pair.working)
    }

    @Test
    fun `pairing fields are checked before anything is sent`() = runTest(dispatcher) {
        settings.welcomeAccepted = true
        val model = model()
        model.boxIsReady()
        advanceUntilIdle()
        model.openPairing()
        assertEquals(Screen.PAIR, model.state.value.screen)

        model.updatePairingAddress("192.168.1.20")
        model.updatePairingCode("12345")
        model.pairAndConnect()

        assertEquals(setOf(PairField.PAIRING_ADDRESS, PairField.CODE, PairField.CONNECTION_ADDRESS), model.state.value.pair.invalid)
        assertTrue(pairings.isEmpty())
        model.updatePairingCode("123456")
        assertEquals(setOf(PairField.PAIRING_ADDRESS, PairField.CONNECTION_ADDRESS), model.state.value.pair.invalid)

        model.back()
        assertEquals(Screen.FIND, model.state.value.screen)
    }

    @Test
    fun `a wrong code is explained and the user stays on the form`() = runTest(dispatcher) {
        settings.welcomeAccepted = true
        val model = model()
        model.openPairing()
        model.updatePairingAddress("192.168.1.20:37123")
        model.updatePairingCode("111111")
        model.updateConnectionAddress("192.168.1.20:41005")
        model.pairAndConnect()
        advanceUntilIdle()

        val state = model.state.value
        assertEquals(Screen.PAIR, state.screen)
        assertEquals(PairProblem.WRONG_CODE, state.pair.problem)
        assertEquals(0, connections)

        pairError = AdbException.ConnectionRefused("192.168.1.20", 37123)
        model.updatePairingCode("482913")
        assertNull(model.state.value.pair.problem)
        model.pairAndConnect()
        advanceUntilIdle()
        assertEquals(PairProblem.WINDOW_CLOSED, model.state.value.pair.problem)
    }

    @Test
    fun `retry connects again to the same box`() = runTest(dispatcher) {
        settings.welcomeAccepted = true
        connectError = AdbException.NotApproved(timedOut = true)
        val model = model()
        model.connectTo(BoxAddress("192.168.1.20"))
        advanceUntilIdle()
        assertEquals(ConnectState.Failed(ConnectProblem.NOT_ACCEPTED_IN_TIME), model.state.value.connect)

        connectError = null
        model.onConnectAction(ConnectAction.RETRY)
        advanceUntilIdle()

        assertEquals(2, connections)
        assertEquals(Screen.BOX, model.state.value.screen)
    }

    @Test
    fun `a connected box is read, marked open, then closed and checked`() = runTest(dispatcher) {
        settings.welcomeAccepted = true
        box.onSwitchOff = { boxOpen = false }
        val model = model()

        model.connectTo(BoxAddress("192.168.1.20"))
        advanceUntilIdle()

        val state = model.state.value
        assertEquals(Screen.BOX, state.screen)
        val profile = state.box!!.profile
        assertEquals("MIBOX3", profile.model)
        assertEquals(DeviceFamily.ANDROID_TV, profile.family)
        assertEquals("a1b2c3d4", state.box.deviceId)
        assertNotNull(state.options)
        assertEquals("a1b2c3d4", pending.all().single().deviceId)
        assertEquals("Xiaomi MIBOX3", settings.knownBoxes()["a1b2c3d4"]?.name)

        model.back()
        assertTrue(model.state.value.leaveDialog)

        model.closeAccess()
        advanceUntilIdle()

        val closed = model.state.value
        assertEquals(Screen.CLOSE, closed.screen)
        assertEquals(ClosePhase.DONE, closed.close.phase)
        assertEquals(CloseOutcome.CLOSED, closed.close.report?.outcome)
        assertFalse(closed.leaveDialog)
        assertTrue(pending.all().isEmpty())
        assertTrue(box.closed)

        model.finishSession()
        assertEquals(Screen.PREPARE, model.state.value.screen)
        assertNull(model.state.value.box)
    }

    @Test
    fun `a custom DNS must be a valid host name before the review`() = runTest(dispatcher) {
        settings.welcomeAccepted = true
        val model = model()
        model.connectTo(BoxAddress("192.168.1.20"))
        advanceUntilIdle()

        model.chooseDns(CustomPrivateDns.RECIPE_ID)
        assertFalse(model.state.value.canReview)
        model.updateCustomDns("1.1.1.1")
        assertFalse(model.state.value.canReview)
        model.updateCustomDns("dns.quad9.net")
        assertTrue(model.state.value.canReview)

        model.review()
        val state = model.state.value
        assertEquals(Screen.REVIEW, state.screen)
        assertEquals(3, state.plan!!.steps.size)

        model.back()
        assertEquals(Screen.BOX, model.state.value.screen)
    }

    @Test
    fun `without a catalog the box can only be closed`() = runTest(dispatcher) {
        settings.welcomeAccepted = true
        val model = model(CatalogLoad.Refused(null))
        assertTrue(model.state.value.catalogRefused)

        model.connectTo(BoxAddress("192.168.1.20"))
        advanceUntilIdle()

        assertEquals(Screen.BOX, model.state.value.screen)
        assertNull(model.state.value.options)
    }

    /** A box answering the profiler's and the closer's commands. */
    private class FakeSession : AdbSession {
        val commands = ArrayList<String>()
        var closed = false
        var onSwitchOff: () -> Unit = {}

        override suspend fun shell(command: List<ShellToken>): ShellResult {
            val line = command.joinToString(" ") { it.value }
            commands += line
            val output = when {
                line == "getprop" -> GETPROP
                line == "pm list packages" -> "package:com.android.vending\npackage:com.google.android.tvlauncher\n"
                line == "pm list features" -> "feature:android.software.leanback\n"
                line.startsWith("df") -> "Filesystem 1K-blocks Used Available Use% Mounted on\n/dev/data 8000000 4000000 4000000 50% /data\n"
                line.startsWith("cmd package resolve-activity") -> "priority=0\ncom.google.android.tvlauncher/.MainActivity\n"
                line == "settings get secure android_id" -> "a1b2c3d4\n"
                line == "settings put global adb_enabled 0" -> "".also { onSwitchOff() }
                line.startsWith("settings get global private_dns") -> "null\n"
                else -> ""
            }
            return ShellResult(0, output)
        }

        override suspend fun switchToUsb(): ShellResult {
            onSwitchOff()
            return ShellResult(null, "")
        }

        override fun close() {
            closed = true
        }
    }

    private companion object {
        val EMPTY_CATALOG = Catalog(
            schemaVersion = 1,
            version = 7,
            expires = Instant.parse("2030-01-01T00:00:00Z"),
            apps = emptyList(),
            recipes = emptyList(),
        )

        val GETPROP = """
            [ro.product.manufacturer]: [Xiaomi]
            [ro.product.model]: [MIBOX3]
            [ro.product.device]: [once]
            [ro.build.version.release]: [9]
            [ro.build.version.sdk]: [28]
            [ro.build.tags]: [release-keys]
            [ro.adb.secure]: [1]
        """.trimIndent()
    }
}
