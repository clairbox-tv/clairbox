package tv.clairbox.core.adb.pairing

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import tv.clairbox.core.adb.protocol.AdbConnection
import tv.clairbox.core.adb.protocol.AdbException
import tv.clairbox.core.adb.protocol.AdbKeyPair
import tv.clairbox.core.adb.protocol.AdbTimeouts
import tv.clairbox.core.adb.protocol.AdbTls
import tv.clairbox.core.adb.protocol.FakeAdbd
import tv.clairbox.core.adb.protocol.InMemoryAdbKeyStore
import tv.clairbox.core.adb.protocol.TestTlsServer
import tv.clairbox.core.adb.shell
import java.io.ByteArrayInputStream
import java.net.ServerSocket
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Date
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class AdbPairingTest {
    private val closeables = ArrayList<AutoCloseable>()

    private val fastTimeouts = AdbTimeouts(connect = 2.seconds, handshake = 3.seconds, approval = 1.seconds, command = 2.seconds)

    @AfterEach
    fun tearDown() {
        closeables.forEach { it.close() }
        closeables.filterIsInstance<FakePairingServer>().forEach { server ->
            assertEquals(emptyList(), server.violations.toList(), "protocol violations seen by the fake box")
        }
        closeables.filterIsInstance<FakeAdbd>().forEach { box ->
            assertEquals(emptyList(), box.violations.toList(), "protocol violations seen by the fake box")
        }
    }

    private fun pairingServer(code: String = "482913") = FakePairingServer(code).also(closeables::add)

    @Test
    fun `pairing with the right code sends our key and returns the box GUID`() = runBlocking<Unit> {
        val box = pairingServer("482913")
        val keyStore = InMemoryAdbKeyStore(sharedKey)

        val paired = AdbPairing.pair("127.0.0.1", box.port, "482913", keyStore, fastTimeouts)

        assertEquals("adb-FAKE1234-AbCdEf", paired.deviceGuid)
        // Like adb, the phone is done once it has the box's PeerInfo; the box handles ours just after.
        waitUntil { box.pairedKeys.isNotEmpty() }
        assertEquals(listOf(sharedKey.publicKeyLine()), box.pairedKeys.toList())
        assertTrue(sharedKey.publicKeyLine().endsWith(" ${AdbKeyPair.KEY_NAME}"))
        assertEquals(0, box.wrongCodes.get())
    }

    @Test
    fun `a new phone key is created and saved on first pairing`() = runBlocking<Unit> {
        val box = pairingServer()
        val keyStore = InMemoryAdbKeyStore()

        AdbPairing.pair("127.0.0.1", box.port, "482913", keyStore, fastTimeouts)

        val saved = assertNotNull(keyStore.load())
        waitUntil { box.pairedKeys.isNotEmpty() }
        assertEquals(listOf(saved.publicKeyLine()), box.pairedKeys.toList())
    }

    @Test
    fun `wrong code is a typed failure on both sides`() = runBlocking<Unit> {
        val box = pairingServer("482913")

        val error = assertFailsWith<AdbException.PairingFailed> {
            AdbPairing.pair("127.0.0.1", box.port, "482914", InMemoryAdbKeyStore(sharedKey), fastTimeouts)
        }

        assertTrue(error.wrongCode)
        assertTrue(box.pairedKeys.isEmpty())
        waitUntil { box.wrongCodes.get() == 1 }
    }

    @Test
    fun `closed pairing port means the dialog is not open on the TV`() = runBlocking<Unit> {
        val port = ServerSocket(0).use { it.localPort }
        assertFailsWith<AdbException.ConnectionRefused> {
            AdbPairing.pair("127.0.0.1", port, "482913", InMemoryAdbKeyStore(sharedKey), fastTimeouts)
        }
    }

    @Test
    fun `a box that stops answering times out`() = runBlocking<Unit> {
        val box = pairingServer().apply { mode = FakePairingServer.Mode.SILENT_AFTER_TLS }
        val error = assertFailsWith<AdbException.Timeout> {
            AdbPairing.pair(
                "127.0.0.1",
                box.port,
                "482913",
                InMemoryAdbKeyStore(sharedKey),
                fastTimeouts.copy(handshake = 500.milliseconds),
            )
        }
        assertEquals("pairing", error.step)
    }

    @Test
    fun `a SPAKE2 message that is not a curve point is a protocol error`() = runBlocking<Unit> {
        val box = pairingServer().apply { mode = FakePairingServer.Mode.GARBAGE_SPAKE2 }
        assertFailsWith<AdbException.ProtocolError> {
            AdbPairing.pair("127.0.0.1", box.port, "482913", InMemoryAdbKeyStore(sharedKey), fastTimeouts)
        }
    }

    @Test
    fun `client and server export the same TLS keying material`() {
        ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress()).use { listener ->
            var serverExport: ByteArray? = null
            val serverThread = thread {
                listener.accept().use { socket ->
                    val session = TestTlsServer.accept(socket.getInputStream(), socket.getOutputStream())
                    serverExport = session.server.adbExportedKey
                    session.output.write(1) // lets the client finish reading
                    session.output.flush()
                }
            }
            java.net.Socket("127.0.0.1", listener.localPort).use { socket ->
                val channel = AdbTls.connect(
                    socket.getInputStream(),
                    socket.getOutputStream(),
                    sharedKey,
                    AdbPairing.EXPORTER_LABEL,
                    AdbPairing.EXPORTED_KEY_SIZE,
                )
                assertEquals(1, channel.input.read())
                serverThread.join(5_000)
                val clientExport = assertNotNull(channel.exportedKeyingMaterial)
                assertEquals(64, clientExport.size)
                assertContentEquals(assertNotNull(serverExport), clientExport)
                assertNotNull(channel.serverCertificate)
            }
        }
    }

    @Test
    fun `after pairing, the box's TLS port accepts the phone without a prompt`() = runBlocking<Unit> {
        val pairing = pairingServer("135790")
        val box = FakeAdbd(
            banner = "device::ro.product.model=Google TV Streamer;ro.build.version.sdk=34;features=shell_v2,cmd",
            requireTls = true,
        ).also(closeables::add)
        val keyStore = InMemoryAdbKeyStore()

        // Before pairing: refused.
        assertFailsWith<AdbException.PairingRequired> {
            AdbConnection.connect("127.0.0.1", box.port, keyStore, fastTimeouts)
        }

        AdbPairing.pair("127.0.0.1", pairing.port, "135790", keyStore, fastTimeouts)
        waitUntil { pairing.pairedKeys.isNotEmpty() }
        // adbd stores the received key line in adb_keys; the TLS port then trusts it.
        val line = pairing.pairedKeys.single()
        box.knownKeys += AdbKeyPair.decodeAndroidPublicKey(java.util.Base64.getDecoder().decode(line.substringBefore(' '))).modulus
        box.scripts["echo ok"] = FakeAdbd.Script(stdout = "ok\n")

        AdbConnection.connect("127.0.0.1", box.port, keyStore, fastTimeouts).use { connection ->
            assertTrue(connection.isTls)
            assertEquals("ok\n", connection.shell(shell("echo", "ok")).output)
        }
        assertEquals(0, box.publicKeyPrompts.get())
    }

    @Test
    fun `our certificate is a self-signed X509 v3 of the ADB key, like AOSP's`() {
        val now = Date(1_700_000_000_000)
        val der = AdbTls.certificate(sharedKey, now)
        val certificate = CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(der)) as X509Certificate

        assertEquals(3, certificate.version)
        assertEquals(java.math.BigInteger.ONE, certificate.serialNumber)
        assertEquals("CN=Adb,O=Android,C=US", certificate.subjectX500Principal.name)
        assertEquals(certificate.subjectX500Principal, certificate.issuerX500Principal)
        assertEquals(now.time / 1000, certificate.notBefore.time / 1000)
        assertEquals(10L * 365 * 24 * 3600, (certificate.notAfter.time - certificate.notBefore.time) / 1000)
        assertContentEquals(sharedKey.publicKeyX509(), certificate.publicKey.encoded)
        assertEquals("SHA256withRSA", certificate.sigAlgName)
        certificate.verify(sharedKey.publicKey) // self-signed with the ADB key
        assertEquals(Int.MAX_VALUE, certificate.basicConstraints)
        assertEquals(setOf("2.5.29.19", "2.5.29.15"), certificate.criticalExtensionOIDs)
        assertEquals(setOf("2.5.29.14"), certificate.nonCriticalExtensionOIDs)
        // digitalSignature, keyCertSign, cRLSign
        assertEquals(listOf(0, 5, 6), certificate.keyUsage.indices.filter { certificate.keyUsage[it] })
    }

    private fun waitUntil(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 2_000_000_000L
        while (!condition()) {
            check(System.nanoTime() < deadline) { "Condition not met in time." }
            Thread.sleep(10)
        }
    }

    companion object {
        private val sharedKey: AdbKeyPair by lazy { AdbKeyPair.generate() }
    }
}
