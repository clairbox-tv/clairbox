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
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.time.Duration

/**
 * The byte pipe under an ADB connection: one TCP socket, a reader coroutine that turns incoming bytes into
 * [AdbMessage]s, and a writer. Kept separate from the handshake and streams so a TLS upgrade (A_STLS) can later swap
 * [input] and [output] for TLS streams without touching them.
 */
internal class AdbTransport private constructor(
    private val socket: Socket,
    private val input: InputStream,
    private val output: OutputStream,
) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineName("adb-reader"))
    private val messages = Channel<AdbMessage>(Channel.UNLIMITED)
    private val writeLock = Any()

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

    private fun readForever(): Nothing {
        while (true) {
            messages.trySend(AdbMessage.read(input))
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

    /** Closes the socket and stops the reader. Never throws. */
    override fun close() {
        fail(AdbException.ConnectionLost())
        scope.cancel()
    }

    companion object {
        /**
         * Opens a TCP connection to [host]:[port] and starts reading.
         *
         * @throws AdbException.ConnectionRefused when nothing listens on the port.
         * @throws AdbException.Unreachable for any other connection failure, including [connectTimeout].
         */
        suspend fun open(host: String, port: Int, connectTimeout: Duration): AdbTransport =
            withContext(Dispatchers.IO) {
                val socket = Socket()
                try {
                    socket.tcpNoDelay = true
                    socket.keepAlive = true
                    socket.connect(InetSocketAddress(host, port), connectTimeout.inWholeMilliseconds.toInt().coerceAtLeast(1))
                    AdbTransport(
                        socket,
                        BufferedInputStream(socket.getInputStream()),
                        BufferedOutputStream(socket.getOutputStream()),
                    ).also { it.startReading() }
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
    }
}
