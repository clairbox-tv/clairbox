package tv.clairbox.core.adb.pairing

import tv.clairbox.core.adb.protocol.AdbKeyPair
import tv.clairbox.core.adb.protocol.TestTlsServer
import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.math.BigInteger
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * The device side of `adb pair`, in-process, for tests: what adbd runs while "Pair device with pairing code" is open
 * on the TV. TLS 1.3 server ([TestTlsServer]), SPAKE2 as bob with the same primitives as the client ([Spake2],
 * [PairingCipher]), and the packet framing and PeerInfo written here by hand. Like adbd, it writes its own packets
 * before reading the client's.
 *
 * @param code the code "shown on the TV".
 * @param guid what the box answers in its PeerInfo.
 */
class FakePairingServer(
    private val code: String,
    private val guid: String = "adb-FAKE1234-AbCdEf",
) : AutoCloseable {
    /** What the fake box does. */
    enum class Mode { NORMAL, SILENT_AFTER_TLS, GARBAGE_SPAKE2 }

    @Volatile
    var mode: Mode = Mode.NORMAL

    /** Public key lines received from clients that paired successfully (what adbd writes to adb_keys). */
    val pairedKeys = CopyOnWriteArrayList<String>()
    val wrongCodes = AtomicInteger()
    val violations = CopyOnWriteArrayList<String>()

    /** Exported keying material of the last session, server side. */
    @Volatile
    var lastExportedKey: ByteArray? = null

    private val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    private val sockets = CopyOnWriteArrayList<Socket>()

    val port: Int get() = server.localPort

    init {
        thread(isDaemon = true, name = "fake-pairing") {
            while (!server.isClosed) {
                val socket = try {
                    server.accept()
                } catch (_: IOException) {
                    break
                }
                sockets += socket
                thread(isDaemon = true, name = "fake-pairing-connection") {
                    try {
                        serve(socket)
                    } catch (_: IOException) {
                        // client went away
                    } catch (e: IllegalStateException) {
                        violations += e.message ?: e.toString()
                    } finally {
                        runCatching { socket.close() }
                    }
                }
            }
        }
    }

    private fun serve(socket: Socket) {
        var certificateModulus: BigInteger? = null
        val tls = TestTlsServer.accept(socket.getInputStream(), socket.getOutputStream()) { certificate ->
            certificateModulus = TestTlsServer.modulusOf(certificate)
            true // any certificate, like adbd while pairing
        }
        if (mode == Mode.SILENT_AFTER_TLS) {
            drain(tls.input)
            return
        }
        val exported = checkNotNull(tls.server.adbExportedKey)
        lastExportedKey = exported
        val input = DataInputStream(tls.input)
        val output = tls.output

        val bob = Spake2(Spake2.Role.BOB, "adb pair server\u0000".toByteArray(), "adb pair client\u0000".toByteArray())
        val bobMessage = bob.generateMessage(code.toByteArray() + exported)
        // y = 2 is not the coordinate of a curve point.
        writePacket(output, 0, if (mode == Mode.GARBAGE_SPAKE2) ByteArray(32).also { it[0] = 2 } else bobMessage)
        val aliceMessage = readPacket(input, 0)
        check(aliceMessage.size == 32) { "SPAKE2 message of ${aliceMessage.size} bytes" }
        if (mode == Mode.GARBAGE_SPAKE2) {
            drain(input)
            return
        }
        val cipher = PairingCipher(bob.processMessage(aliceMessage))

        val info = ByteArray(8192)
        info[0] = 1 // ADB_DEVICE_GUID
        guid.toByteArray().copyInto(info, 1)
        writePacket(output, 1, cipher.encrypt(info))

        val sealed = readPacket(input, 1)
        val theirs = try {
            cipher.decrypt(sealed)
        } catch (_: org.bouncycastle.crypto.InvalidCipherTextException) {
            wrongCodes.incrementAndGet()
            return // adbd drops the connection
        }
        check(theirs.size == 8192) { "PeerInfo of ${theirs.size} bytes" }
        check(theirs[0].toInt() == 0) { "PeerInfo type ${theirs[0]}" }
        val end = (1 until 8192).first { theirs[it] == 0.toByte() }
        val line = String(theirs, 1, end - 1, Charsets.US_ASCII)
        val keyBytes = Base64.getDecoder().decode(line.substringBefore(' '))
        val modulus = AdbKeyPair.decodeAndroidPublicKey(keyBytes).modulus
        check(modulus == certificateModulus) { "The TLS certificate and the PeerInfo key differ" }
        pairedKeys += line
    }

    /** Reads and ignores everything until the client hangs up. */
    private fun drain(input: java.io.InputStream) {
        val buffer = ByteArray(1024)
        while (input.read(buffer) >= 0) {
            // ignored
        }
    }

    private fun writePacket(output: OutputStream, type: Int, payload: ByteArray) {
        val header = ByteBuffer.allocate(6).put(1).put(type.toByte()).putInt(payload.size).array()
        output.write(header + payload)
        output.flush()
    }

    private fun readPacket(input: DataInputStream, type: Int): ByteArray {
        val version = input.readUnsignedByte()
        val actualType = input.readUnsignedByte()
        val size = input.readInt()
        check(version == 1) { "Packet version $version" }
        check(actualType == type) { "Packet type $actualType, expected $type" }
        check(size in 1..16384) { "Packet size $size" }
        return ByteArray(size).also(input::readFully)
    }

    override fun close() {
        runCatching { server.close() }
        sockets.forEach { runCatching { it.close() } }
    }
}
