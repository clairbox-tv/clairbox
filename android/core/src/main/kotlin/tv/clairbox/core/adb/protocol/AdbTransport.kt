package tv.clairbox.core.adb.protocol

import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.bouncycastle.tls.TlsFatalAlert
import org.bouncycastle.tls.TlsFatalAlertReceived
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import kotlin.time.Duration

/**
 * The byte pipe under an ADB connection: one TCP socket, a reader coroutine that turns incoming bytes into
 * [AdbMessage]s, and a writer. Kept separate from the handshake and streams so the TLS upgrade (A_STLS, see
 * [upgradeToTls]) swaps [input] and [output] for TLS streams without touching them.
 */
internal class AdbTransport private constructor(
    private val socket: Socket,
    @Volatile private var input: InputStream,
    @Volatile private var output: OutputStream,
) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineName("adb-reader"))
    private val messages = Channel<AdbMessage>(Channel.UNLIMITED)
    private val writeLock = Any()

    /** The reader stops after an A_STLS message and waits here until [upgradeToTls] swapped the streams. */
    private val resumeReading = Channel<Unit>(Channel.CONFLATED)

    @Volatile
    private var tls: AdbTls.TlsChannel? = null

    /** True once the connection runs over TLS (wireless debugging). */
    val isTls: Boolean get() = tls != null

    @Volatile
    private var failure: AdbException? = null

    /** Largest payload we may send: 4096 until the box's CNXN, then what it announced (capped). */
    @Volatile
    var maxPayload: Int = AdbProtocol.MAX_PAYLOAD_BEFORE_CNXN

    val isOpen: Boolean get() = failure == null && !socket.isClosed

    private fun startReading() {
        scope.launch {
            val error = try {
                readForever()
            } catch (e: AdbException) {
                e
            } catch (e: IOException) {
                AdbException.ConnectionLost(e)
            } catch (e: RuntimeException) {
                AdbException.ProtocolError("Unexpected error while reading.", e)
            }
            fail(error)
        }
    }

    private suspend fun readForever(): Nothing {
        while (true) {
            val message = AdbMessage.read(input)
            messages.trySend(message)
            // After A_STLS the next bytes are a TLS handshake: stop reading until the streams are swapped.
            if (message.command == AdbProtocol.A_STLS) resumeReading.receive()
        }
    }

    private fun fail(error: AdbException) {
        if (failure == null) failure = error
        messages.close()
        runCatching { socket.close() }
    }

    /** Sends one message. Runs on [Dispatchers.IO]. */
    suspend fun send(message: AdbMessage) {
        require(message.payload.size <= maxPayload) {
            "Payload of ${message.payload.size} bytes is over the $maxPayload limit."
        }
        failure?.let { throw it }
        withContext(Dispatchers.IO) {
            try {
                synchronized(writeLock) {
                    output.write(message.encode())
                    output.flush()
                }
            } catch (e: IOException) {
                val error = AdbException.ConnectionLost(e)
                fail(error)
                throw failure ?: error
            }
        }
    }

    /** Next message from the box, waiting at most [timeout]; null on timeout. Throws when the connection ended. */
    suspend fun receive(timeout: Duration): AdbMessage? = withTimeoutOrNull(timeout) { receive() }

    /** Next message from the box. Throws the reason (usually [AdbException.ConnectionLost]) when the connection ended. */
    suspend fun receive(): AdbMessage {
        val result = messages.receiveCatching()
        return result.getOrNull() ?: throw (failure ?: AdbException.ConnectionLost())
    }

    /**
     * Runs the TLS 1.3 client handshake with [keyPair]'s certificate on the raw socket, then continues reading and
     * writing ADB messages over TLS. Call it only right after the box's A_STLS was received and our A_STLS sent: the
     * reader is paused then. [timeout] bounds the handshake.
     *
     * @throws AdbException.PairingRequired when the box refused our certificate or dropped the connection during the
     *   handshake (what adbd does with a key it does not know).
     * @throws AdbException.Timeout when the box stopped answering.
     * @throws AdbException.ProtocolError when the TLS stacks could not agree; the transport is closed in all cases.
     */
    suspend fun upgradeToTls(keyPair: AdbKeyPair, timeout: Duration) {
        check(tls == null) { "Already using TLS." }
        withContext(Dispatchers.IO) {
            try {
                socket.soTimeout = timeout.inWholeMilliseconds.toInt().coerceAtLeast(1)
                val channel = synchronized(writeLock) { AdbTls.connect(input, output, keyPair) }
                socket.soTimeout = 0
                tls = channel
                input = channel.input
                output = channel.output
            } catch (e: IOException) {
                val error = when {
                    AdbTls.isCertificateRejection(e) -> AdbException.PairingRequired(e)
                    e is SocketTimeoutException -> AdbException.Timeout("TLS handshake")
                    // Another alert: the two TLS stacks do not agree (versions, ciphers, signatures).
                    e is TlsFatalAlert || e is TlsFatalAlertReceived ->
                        AdbException.ProtocolError("TLS handshake failed.", e)
                    // adbd refuses an unknown key by closing the connection as soon as it sees our certificate,
                    // often before the end of our handshake flight: a reset here means "not paired".
                    else -> AdbException.PairingRequired(e)
                }
                fail(error)
                throw error
            }
        }
        resumeReading.trySend(Unit)
    }

    /** Closes the socket and stops the reader. Never throws. */
    override fun close() {
        fail(AdbException.ConnectionLost())
        scope.cancel()
    }

    companion object {
        /**
         * Opens a TCP socket to [host]:[port] (no delay, keep-alive).
         *
         * @throws AdbException.ConnectionRefused when nothing listens on the port.
         * @throws AdbException.Unreachable for any other connection failure, including [connectTimeout].
         */
        fun connectSocket(host: String, port: Int, connectTimeout: Duration): Socket {
            val socket = Socket()
            try {
                socket.tcpNoDelay = true
                socket.keepAlive = true
                socket.connect(InetSocketAddress(host, port), connectTimeout.inWholeMilliseconds.toInt().coerceAtLeast(1))
                return socket
            } catch (e: IOException) {
                runCatching { socket.close() }
                throw if (e is ConnectException && e.message.orEmpty().contains("refused", ignoreCase = true)) {
                    AdbException.ConnectionRefused(host, port)
                } else {
                    AdbException.Unreachable(host, port, e)
                }
            } catch (e: IllegalArgumentException) {
                runCatching { socket.close() }
                throw AdbException.Unreachable(host, port, e)
            }
        }

        /**
         * Opens a TCP connection to [host]:[port] and starts reading.
         *
         * @throws AdbException.ConnectionRefused when nothing listens on the port.
         * @throws AdbException.Unreachable for any other connection failure, including [connectTimeout].
         */
        suspend fun open(host: String, port: Int, connectTimeout: Duration): AdbTransport =
            withContext(Dispatchers.IO) {
                val socket = connectSocket(host, port, connectTimeout)
                try {
                    AdbTransport(
                        socket,
                        BufferedInputStream(socket.getInputStream()),
                        BufferedOutputStream(socket.getOutputStream()),
                    ).also { it.startReading() }
                } catch (e: IOException) {
                    runCatching { socket.close() }
                    throw AdbException.Unreachable(host, port, e)
                }
            }
    }
}
