package tv.clairbox.core.adb.protocol

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.OutputStream
import java.math.BigInteger
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * The device side of ADB, in-process, for tests: listens on 127.0.0.1 (random port) and behaves like a box's adbd.
 * Framing, key decoding and signature checks are written here independently of the production code, so the tests
 * check the client against the protocol rather than against itself.
 */
class FakeAdbd(
    private val banner: String = "device::ro.product.model=AFTKRT;ro.build.version.sdk=28;features=shell_v2,cmd",
    private val maxData: Int = 4096,
    private val requireTls: Boolean = false,
) : AutoCloseable {

    /** What the "user" does with the "Allow USB debugging?" prompt. */
    enum class Approval { ACCEPT, IGNORE, REFUSE_BY_CLOSING }

    /** Scripted answer to one command line. */
    data class Script(
        val stdout: String = "",
        val stderr: String = "",
        val exitCode: Int = 0,
        val hang: Boolean = false,
        val dropAfterFirstChunk: Boolean = false,
    )

    @Volatile
    var approval: Approval = Approval.ACCEPT

    /** Public keys the box trusts ("Always allow"). */
    val knownKeys = CopyOnWriteArrayList<BigInteger>()
    val scripts = ConcurrentHashMap<String, Script>()
    val openedServices = CopyOnWriteArrayList<String>()
    val violations = CopyOnWriteArrayList<String>()
    val publicKeyPrompts = AtomicInteger()
    val signaturesAccepted = AtomicInteger()
    val signaturesRejected = AtomicInteger()
    val writesSent = AtomicInteger()
    val stdinCloses = AtomicInteger()
    val clientCloses = AtomicInteger()
    val usbRestarts = AtomicInteger()

    /** TLS mode: handshakes that ended with our certificate trusted, and those where the box refused it. */
    val tlsSessions = AtomicInteger()
    val tlsRejections = AtomicInteger()

    /** TLS mode: moduli of the client certificates presented. */
    val clientCertificateKeys = CopyOnWriteArrayList<BigInteger>()

    @Volatile
    var clientVersion = 0

    @Volatile
    var clientMaxData = 0

    @Volatile
    var clientBanner = ""

    private val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    private val connections = CopyOnWriteArrayList<Socket>()
    private val random = SecureRandom()

    val port: Int get() = server.localPort

    init {
        thread(isDaemon = true, name = "fake-adbd") {
            while (!server.isClosed) {
                val socket = try {
                    server.accept()
                } catch (_: IOException) {
                    break
                }
                connections += socket
                thread(isDaemon = true, name = "fake-adbd-connection") {
                    try {
                        Session(socket).serve()
                    } catch (_: EOFException) {
                        // client went away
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

    override fun close() {
        runCatching { server.close() }
        connections.forEach { runCatching { it.close() } }
    }

    private class Message(val command: Int, val arg0: Int, val arg1: Int, val payload: ByteArray)

    private inner class Session(private val socket: Socket) {
        private var input = DataInputStream(BufferedInputStream(socket.getInputStream()))
        private var output: OutputStream = socket.getOutputStream()
        private var nextRemoteId = 1000
        private var sendLimit = maxData

        fun serve() {
            val hello = read()
            check(hello.command == CNXN) { "First message must be CNXN, got ${name(hello.command)}" }
            clientVersion = hello.arg0
            clientMaxData = hello.arg1
            clientBanner = String(hello.payload, Charsets.UTF_8)
            sendLimit = minOf(maxData, hello.arg1)

            if (requireTls) {
                if (!secure()) return
            } else if (!authenticate()) {
                return
            }
            write(CNXN, 0x01000001, maxData, banner.toByteArray(Charsets.UTF_8))

            while (true) {
                val message = read()
                when (message.command) {
                    OPEN -> open(message.arg0, cString(message.payload))
                    WRTE -> recordClientWrite(message) // late close-stdin of a finished stream
                    CLSE -> clientCloses.incrementAndGet()
                    OKAY -> Unit
                    else -> violations += "Unexpected ${name(message.command)} after CNXN"
                }
            }
        }

        /**
         * Android 11+ wireless debugging, as adbd: STLS, the client answers STLS, TLS 1.3 handshake requiring a client
         * certificate whose key must be one of [knownKeys] (paired). False when the box refused the client.
         */
        private fun secure(): Boolean {
            write(STLS, 0x01000000, 0)
            val answer = read()
            check(answer.command == STLS) { "Expected STLS, got ${name(answer.command)}" }
            check(answer.arg0 == 0x01000000) { "STLS version ${answer.arg0}" }
            val session = try {
                TestTlsServer.accept(input, output) { certificate ->
                    val modulus = TestTlsServer.modulusOf(certificate)
                    clientCertificateKeys += modulus
                    modulus in knownKeys
                }
            } catch (_: IOException) {
                tlsRejections.incrementAndGet()
                return false
            }
            tlsSessions.incrementAndGet()
            input = DataInputStream(session.input)
            output = session.output
            return true
        }

        private fun authenticate(): Boolean {
            var token = newToken()
            write(AUTH, 1, 0, token)
            while (true) {
                val message = read()
                check(message.command == AUTH) { "Expected AUTH, got ${name(message.command)}" }
                when (message.arg0) {
                    2 -> if (knownKeys.any { verifySignature(it, token, message.payload) }) {
                        signaturesAccepted.incrementAndGet()
                        return true
                    } else {
                        signaturesRejected.incrementAndGet()
                        token = newToken()
                        write(AUTH, 1, 0, token)
                    }
                    3 -> {
                        publicKeyPrompts.incrementAndGet()
                        val modulus = parsePublicKeyPayload(message.payload)
                        when (approval) {
                            Approval.ACCEPT -> {
                                knownKeys += modulus
                                return true
                            }
                            Approval.IGNORE -> while (true) read()
                            Approval.REFUSE_BY_CLOSING -> return false
                        }
                    }
                    else -> error("Unexpected AUTH type ${message.arg0}")
                }
            }
        }

        private fun open(localId: Int, service: String) {
            openedServices += service
            if (service == "usb:") {
                restartInUsbMode(localId)
                return
            }
            val v2 = service.startsWith("shell,v2,raw:")
            val command = when {
                v2 -> service.removePrefix("shell,v2,raw:")
                service.startsWith("shell:") -> service.removePrefix("shell:")
                else -> {
                    write(CLSE, 0, localId)
                    return
                }
            }
            if (v2 && !banner.contains("shell_v2")) {
                violations += "shell v2 requested but not announced"
            }
            val script = scripts[command] ?: Script(stderr = "/system/bin/sh: $command: not found\n", exitCode = 127)
            val remoteId = nextRemoteId++
            write(OKAY, remoteId, localId)
            if (script.hang) {
                // Never answers; waits for the client to give up and close the stream.
                while (true) {
                    val message = read()
                    if (message.command == WRTE) acknowledgeClientWrite(message, remoteId, localId)
                    if (message.command == CLSE && message.arg1 == remoteId) {
                        clientCloses.incrementAndGet()
                        return
                    }
                }
            }
            val data = if (v2) {
                v2Packet(1, script.stdout.toByteArray()) + v2Packet(2, script.stderr.toByteArray()) +
                    v2Packet(3, byteArrayOf(script.exitCode.toByte()))
            } else {
                (script.stdout + script.stderr).toByteArray()
            }
            var offset = 0
            while (offset < data.size) {
                val end = minOf(data.size, offset + sendLimit)
                write(WRTE, remoteId, localId, data.copyOfRange(offset, end))
                writesSent.incrementAndGet()
                offset = end
                if (script.dropAfterFirstChunk) {
                    socket.close()
                    throw EOFException()
                }
                if (!awaitOkay(remoteId, localId)) return
            }
            write(CLSE, remoteId, localId)
        }

        /** adbd's `usb:` service: answers, then restarts without its network port (the socket drops). */
        private fun restartInUsbMode(localId: Int) {
            val remoteId = nextRemoteId++
            write(OKAY, remoteId, localId)
            write(WRTE, remoteId, localId, "restarting in USB mode\n".toByteArray())
            awaitOkay(remoteId, localId)
            write(CLSE, remoteId, localId)
            usbRestarts.incrementAndGet()
            socket.close()
            throw EOFException()
        }

        /** Waits for the OKAY of our last WRTE (flow control). False when the client closed the stream instead. */
        private fun awaitOkay(remoteId: Int, localId: Int): Boolean {
            while (true) {
                val message = read()
                when {
                    message.command == OKAY && message.arg1 == remoteId -> {
                        if (message.arg0 != localId) violations += "OKAY with wrong local id"
                        return true
                    }
                    message.command == WRTE -> acknowledgeClientWrite(message, remoteId, localId)
                    message.command == CLSE && message.arg1 == remoteId -> {
                        clientCloses.incrementAndGet()
                        return false
                    }
                    else -> violations += "Unexpected ${name(message.command)} while waiting for OKAY"
                }
            }
        }

        private fun acknowledgeClientWrite(message: Message, remoteId: Int, localId: Int) {
            if (message.arg1 != remoteId || message.arg0 != localId) violations += "WRTE with wrong ids"
            recordClientWrite(message)
            write(OKAY, remoteId, localId)
        }

        private fun recordClientWrite(message: Message) {
            if (message.payload.contentEquals(byteArrayOf(4, 0, 0, 0, 0))) {
                stdinCloses.incrementAndGet()
            } else {
                violations += "Unexpected client data"
            }
        }

        private fun read(): Message {
            val header = ByteArray(24)
            input.readFully(header)
            val buffer = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            val command = buffer.int
            val arg0 = buffer.int
            val arg1 = buffer.int
            val length = buffer.int
            val check = buffer.int
            val magic = buffer.int
            check(magic == command.inv()) { "Bad magic" }
            val limit = if (command == CNXN || command == AUTH) 4096 else maxData
            check(length in 0..limit) { "Payload of $length bytes over the limit $limit" }
            val payload = ByteArray(length).also(input::readFully)
            check(check == payload.sumOf { it.toInt() and 0xff }) { "Bad data_check for ${name(command)}" }
            return Message(command, arg0, arg1, payload)
        }

        private fun write(command: Int, arg0: Int, arg1: Int, payload: ByteArray = ByteArray(0)) {
            val buffer = ByteBuffer.allocate(24 + payload.size).order(ByteOrder.LITTLE_ENDIAN)
            buffer.putInt(command).putInt(arg0).putInt(arg1).putInt(payload.size)
            buffer.putInt(0) // like recent adbd: no checksum
            buffer.putInt(command.inv()).put(payload)
            synchronized(output) {
                output.write(buffer.array())
                output.flush()
            }
        }

        private fun newToken(): ByteArray = ByteArray(20).also(random::nextBytes)
    }

    companion object {
        const val CNXN = 0x4e584e43
        const val AUTH = 0x48545541
        const val OPEN = 0x4e45504f
        const val OKAY = 0x59414b4f
        const val CLSE = 0x45534c43
        const val WRTE = 0x45545257
        const val STLS = 0x534c5453

        private val TWO_POW_32: BigInteger = BigInteger.ONE.shiftLeft(32)
        private val F4: BigInteger = BigInteger.valueOf(65537)
        private val SHA1_DIGEST_INFO = byteArrayOf(
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14,
        )

        fun name(command: Int): String = String(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(command).array())

        fun cString(bytes: ByteArray): String {
            check(bytes.isNotEmpty() && bytes.last() == 0.toByte()) { "Service name must end with NUL" }
            return String(bytes, 0, bytes.size - 1, Charsets.UTF_8)
        }

        fun v2Packet(id: Int, data: ByteArray): ByteArray =
            ByteBuffer.allocate(5 + data.size).order(ByteOrder.LITTLE_ENDIAN).put(id.toByte()).putInt(data.size)
                .put(data).array()

        /** Fields of adbd's RSAPublicKey struct, decoded by hand. */
        class AndroidKey(val words: Int, val n0inv: Long, val modulus: BigInteger, val rr: BigInteger, val exponent: Long)

        fun decodeAndroidKey(bytes: ByteArray): AndroidKey {
            check(bytes.size == 524) { "Android key must be 524 bytes, got ${bytes.size}" }
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val words = buffer.int
            val n0inv = buffer.int.toLong() and 0xffffffffL
            val n = ByteArray(256).also { buffer.get(it) }
            val rr = ByteArray(256).also { buffer.get(it) }
            val exponent = buffer.int.toLong() and 0xffffffffL
            return AndroidKey(words, n0inv, BigInteger(1, n.reversedArray()), BigInteger(1, rr.reversedArray()), exponent)
        }

        /** Parses AUTH RSAPUBLICKEY ("base64 name\0") and checks the key the way adbd would. Returns the modulus. */
        fun parsePublicKeyPayload(payload: ByteArray): BigInteger {
            val text = cString(payload)
            val base64 = text.substringBefore(' ')
            check(text.substringAfter(' ', "") == "clairbox@android") { "Unexpected key name in '$text'" }
            val key = decodeAndroidKey(Base64.getDecoder().decode(base64))
            check(key.words == 64) { "len must be 64" }
            check(key.exponent == 65537L) { "exponent must be 65537" }
            check(key.modulus.multiply(BigInteger.valueOf(key.n0inv)).mod(TWO_POW_32) == TWO_POW_32 - BigInteger.ONE) {
                "n0inv is not -1/n mod 2^32"
            }
            check(key.rr == BigInteger.ONE.shiftLeft(4096).mod(key.modulus)) { "rr is not 2^4096 mod n" }
            return key.modulus
        }

        /** PKCS#1 v1.5 verification of a signature over DigestInfo(SHA-1) || token, done with BigInteger only. */
        fun verifySignature(modulus: BigInteger, token: ByteArray, signature: ByteArray): Boolean {
            val k = (modulus.bitLength() + 7) / 8
            if (signature.size != k) return false
            val decrypted = BigInteger(1, signature).modPow(F4, modulus).toByteArray().let { raw ->
                // left-pad (or strip the sign byte) to k bytes
                val out = ByteArray(k)
                val n = minOf(k, raw.size)
                System.arraycopy(raw, raw.size - n, out, k - n, n)
                out
            }
            val digestInfo = SHA1_DIGEST_INFO + token
            val expected = ByteArrayOutputStream().apply {
                write(0x00)
                write(0x01)
                repeat(k - 3 - digestInfo.size) { write(0xff) }
                write(0x00)
                write(digestInfo)
            }.toByteArray()
            return decrypted.contentEquals(expected)
        }
    }
}
