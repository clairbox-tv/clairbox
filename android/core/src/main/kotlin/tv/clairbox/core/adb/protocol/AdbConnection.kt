package tv.clairbox.core.adb.protocol

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import tv.clairbox.core.adb.AdbSession
import tv.clairbox.core.adb.ShellResult
import tv.clairbox.core.adb.ShellToken
import tv.clairbox.core.adb.toCommandLine
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration

/**
 * An authenticated ADB session with one box over the network, speaking the ADB wire protocol directly: no adb binary
 * is needed. Both kinds of network debugging work: legacy ADB over TCP (port 5555, RSA prompt on the TV) and Android
 * 11+ wireless debugging (random port, TLS 1.3, once the phone was paired with
 * [tv.clairbox.core.adb.pairing.AdbPairing]).
 *
 * Create it with [connect]. Commands run one at a time; each opens its own stream. Use it from any coroutine: all
 * network work runs on [Dispatchers.IO].
 */
public class AdbConnection private constructor(
    private val transport: AdbTransport,
    /** What the box announced in its CNXN. */
    public val banner: DeviceBanner,
    private val timeouts: AdbTimeouts,
) : AdbSession {
    private val commandLock = Mutex()
    private val nextLocalId = AtomicInteger(0)

    /** The box's `key=value` properties from its banner (`ro.product.model`, `ro.product.device`…). */
    public val deviceProperties: Map<String, String> get() = banner.properties

    /** Features of the box's adbd (`shell_v2`, `cmd`…). */
    public val features: Set<String> get() = banner.features

    /** Largest payload sent on this connection: the box's announced maximum, capped at 256 KiB. */
    public val maxPayload: Int get() = transport.maxPayload

    /** False once the connection was closed or lost. */
    public val isOpen: Boolean get() = transport.isOpen

    /** True when the box asked for TLS (wireless debugging) and the session is encrypted. */
    public val isTls: Boolean get() = transport.isTls

    /** Runs [command] with the default command timeout of [AdbTimeouts.command]. */
    override suspend fun shell(command: List<ShellToken>): ShellResult = shell(command, timeouts.command)

    /**
     * Runs [command] on the box and returns its output (stdout and stderr, UTF-8, in arrival order).
     *
     * Uses `shell,v2,raw:` when the box supports shell v2, which gives the exit code; otherwise `shell:` and the exit
     * code is null. When [timeout] elapses, the stream is closed and the partial output is returned with
     * `timedOut = true`; the connection stays usable.
     *
     * @throws AdbException.ConnectionLost when the connection drops during the command.
     * @throws AdbException.ProtocolError when the box refuses to open the shell service or sends malformed data.
     * @throws IllegalArgumentException when [command] is empty or too long for one message.
     */
    public suspend fun shell(command: List<ShellToken>, timeout: Duration): ShellResult {
        require(command.isNotEmpty()) { "Empty command." }
        return commandLock.withLock {
            withContext(Dispatchers.IO) { runShell(command.toCommandLine(), timeout) }
        }
    }

    /**
     * Asks adbd to restart in USB mode (the `usb:` service, as `adb usb`): it stops listening on the network and this
     * connection drops. The box's answer is returned; a connection that drops before the answer arrives gives an
     * empty result, since that is the expected outcome. Never use the connection afterwards.
     */
    override suspend fun switchToUsb(): ShellResult = commandLock.withLock {
        withContext(Dispatchers.IO) {
            try {
                runService(USB_SERVICE, v2 = false, timeout = timeouts.command)
            } catch (_: AdbException.ConnectionLost) {
                ShellResult(exitCode = null, output = "")
            }
        }
    }

    private suspend fun runShell(commandLine: String, timeout: Duration): ShellResult {
        val v2 = banner.supportsShellV2
        return runService(if (v2) "shell,v2,raw:$commandLine" else "shell:$commandLine", v2, timeout)
    }

    /** Opens [service] on a new stream and collects what it writes until it closes (or [timeout]). */
    private suspend fun runService(service: String, v2: Boolean, timeout: Duration): ShellResult {
        val stream = ShellStream(newLocalId(), v2)
        transport.send(AdbMessage(AdbProtocol.A_OPEN, stream.localId, 0, service.toByteArray(Charsets.UTF_8) + 0))
        val finished = withTimeoutOrNull(timeout) { stream.run() }
        if (finished == null) {
            // Best effort: tell the box to stop; a late answer is ignored because its stream id is never reused.
            runCatching { transport.send(AdbMessage(AdbProtocol.A_CLSE, stream.localId, stream.remoteId)) }
            return ShellResult(exitCode = stream.exitCode, output = stream.output.text(), timedOut = true)
        }
        return ShellResult(exitCode = stream.exitCode, output = stream.output.text())
    }

    private fun newLocalId(): Int {
        var id = nextLocalId.incrementAndGet()
        while (id == 0) id = nextLocalId.incrementAndGet() // 0 means "no stream" in the protocol
        return id
    }

    /** One shell stream: OPEN → OKAY → WRTE… (each acknowledged with OKAY) → CLSE. */
    private inner class ShellStream(val localId: Int, val v2: Boolean) {
        var remoteId: Int = 0
        var exitCode: Int? = null
        val output = ShellV2.Output()
        private val decoder = ShellV2.Decoder()
        private var stdinClosed = false

        /** Pumps messages until the stream ends. */
        suspend fun run() {
            while (true) {
                val message = transport.receive()
                when (message.command) {
                    AdbProtocol.A_CNXN, AdbProtocol.A_AUTH ->
                        throw AdbException.ProtocolError("The box restarted the session.")
                    AdbProtocol.A_OKAY, AdbProtocol.A_WRTE, AdbProtocol.A_CLSE ->
                        if (message.arg1 == localId && handle(message)) return
                    else -> Unit // A_SYNC and unknown commands: nothing to do for a stream
                }
                // Messages for other local ids belong to earlier, closed streams: ignored.
            }
        }

        /** Handles a message for this stream; true when the stream is finished. */
        private suspend fun handle(message: AdbMessage): Boolean {
            when (message.command) {
                AdbProtocol.A_OKAY -> {
                    if (remoteId == 0) remoteId = message.arg0
                    // Shell v2 keeps stdin open; close it so a command that reads stdin cannot hang.
                    if (v2 && !stdinClosed) {
                        stdinClosed = true
                        transport.send(
                            AdbMessage(AdbProtocol.A_WRTE, localId, remoteId, ShellV2.packet(ShellV2.ID_CLOSE_STDIN)),
                        )
                    }
                    // Later OKAYs acknowledge that write: nothing else to do.
                }
                AdbProtocol.A_WRTE -> {
                    if (remoteId == 0) remoteId = message.arg0
                    transport.send(AdbMessage(AdbProtocol.A_OKAY, localId, message.arg0))
                    if (!v2) {
                        output.append(message.payload)
                    } else if (consumeV2(message.payload)) {
                        transport.send(AdbMessage(AdbProtocol.A_CLSE, localId, remoteId))
                        return true
                    }
                }
                AdbProtocol.A_CLSE -> {
                    if (remoteId == 0) throw AdbException.ProtocolError("The box refused to open a shell.")
                    return true
                }
            }
            return false
        }

        /** Feeds shell v2 data; true once the exit packet arrived. */
        private fun consumeV2(data: ByteArray): Boolean {
            for (packet in decoder.feed(data)) {
                when (packet.id) {
                    ShellV2.ID_STDOUT, ShellV2.ID_STDERR -> output.append(packet.data)
                    ShellV2.ID_EXIT -> {
                        exitCode = if (packet.data.isEmpty()) null else packet.data[0].toInt() and 0xff
                        return true
                    }
                }
            }
            return false
        }
    }

    /** Closes the connection. Never throws; safe to call more than once. */
    override fun close() {
        runCatching { transport.close() }
    }

    public companion object {
        /** Port of legacy ADB over network. */
        public const val DEFAULT_PORT: Int = 5555

        /** adbd service that restarts it in USB mode (no network). */
        private const val USB_SERVICE = "usb:"

        /**
         * Connects to the box at [host]:[port] and authenticates with the key from [keyStore] (created and saved on
         * first use, so the TV's "Always allow" keeps working).
         *
         * Authentication: the box sends a token, we sign it with the stored key; if the box does not know the key it
         * sends another token, we send our public key and the TV asks the user. [onState] then receives
         * [AdbConnectionState.WaitingForApproval] and we wait up to [AdbTimeouts.approval] for the box's answer.
         * [onState] is called on a background thread; it must not block.
         *
         * Wireless debugging (Android 11+): the box answers our CNXN with A_STLS. We answer A_STLS, run a TLS 1.3
         * handshake with a certificate made from the same key, and the box sends its CNXN over TLS. There is no prompt:
         * the box accepts the key only if it was paired before (see [tv.clairbox.core.adb.pairing.AdbPairing]).
         *
         * @throws AdbException.ConnectionRefused network debugging is off on the box.
         * @throws AdbException.Unreachable the box cannot be reached.
         * @throws AdbException.NotApproved the user refused or did not answer the prompt.
         * @throws AdbException.PairingRequired the box uses wireless debugging and does not know this phone's key.
         * @throws AdbException.Timeout the box stopped answering during the handshake.
         * @throws AdbException.ProtocolError the box sent something unexpected.
         * @throws AdbException.ConnectionLost the connection dropped during the handshake.
         */
        public suspend fun connect(
            host: String,
            port: Int = DEFAULT_PORT,
            keyStore: AdbKeyStore,
            timeouts: AdbTimeouts = AdbTimeouts(),
            onState: (AdbConnectionState) -> Unit = {},
        ): AdbConnection {
            onState(AdbConnectionState.Connecting)
            var transport: AdbTransport? = null
            try {
                val keyPair = withContext(Dispatchers.IO) { keyStore.loadOrCreate() }
                transport = AdbTransport.open(host, port, timeouts.connect)
                val banner = handshake(transport, keyPair, timeouts, onState)
                val connection = AdbConnection(transport, banner, timeouts)
                onState(AdbConnectionState.Connected(banner))
                return connection
            } catch (e: AdbException) {
                transport?.close()
                onState(AdbConnectionState.Failed(e))
                throw e
            } catch (e: Throwable) {
                transport?.close()
                throw e
            }
        }

        /** CNXN, then AUTH until the box answers with its own CNXN. Returns the box's banner. */
        private suspend fun handshake(
            transport: AdbTransport,
            keyPair: AdbKeyPair,
            timeouts: AdbTimeouts,
            onState: (AdbConnectionState) -> Unit,
        ): DeviceBanner {
            transport.send(
                AdbMessage(
                    AdbProtocol.A_CNXN,
                    AdbProtocol.VERSION,
                    AdbProtocol.MAX_PAYLOAD,
                    AdbProtocol.HOST_BANNER.toByteArray(Charsets.UTF_8),
                ),
            )
            var signatureSent = false
            var waitingForApproval = false
            var tls = false
            while (true) {
                val message = try {
                    transport.receive(if (waitingForApproval) timeouts.approval else timeouts.handshake)
                } catch (e: AdbException.ConnectionLost) {
                    when {
                        // A box that drops the connection while its prompt is shown has been told "no".
                        waitingForApproval -> throw AdbException.NotApproved(timedOut = false)
                        // TLS 1.3 tells the client nothing during the handshake when the server refuses its
                        // certificate: the refusal (an alert, or a closed socket) comes instead of the box's CNXN.
                        tls -> throw AdbException.PairingRequired(e)
                        else -> throw e
                    }
                } ?: throw if (waitingForApproval) {
                    AdbException.NotApproved(timedOut = true)
                } else {
                    AdbException.Timeout("handshake")
                }

                when (message.command) {
                    AdbProtocol.A_CNXN -> {
                        if (message.arg1 <= 0) throw AdbException.ProtocolError("The box announced no payload size.")
                        transport.maxPayload = minOf(message.arg1, AdbProtocol.MAX_PAYLOAD)
                        return DeviceBanner.parse(String(message.payload, Charsets.UTF_8))
                    }
                    AdbProtocol.A_AUTH -> {
                        // adbd never sends AUTH in TLS mode (the certificate is the authentication).
                        if (tls) throw AdbException.ProtocolError("AUTH over TLS.")
                        if (message.arg0 != AdbProtocol.AUTH_TOKEN) {
                            throw AdbException.ProtocolError("Unexpected AUTH type ${message.arg0}.")
                        }
                        if (message.payload.size != AdbProtocol.AUTH_TOKEN_SIZE) {
                            throw AdbException.ProtocolError("AUTH token of ${message.payload.size} bytes.")
                        }
                        when {
                            waitingForApproval -> throw AdbException.NotApproved(timedOut = false)
                            !signatureSent -> {
                                signatureSent = true
                                val signature = keyPair.signToken(message.payload)
                                transport.send(AdbMessage(AdbProtocol.A_AUTH, AdbProtocol.AUTH_SIGNATURE, 0, signature))
                            }
                            else -> {
                                // The box does not know our key: send it, the TV asks the user.
                                waitingForApproval = true
                                transport.send(
                                    AdbMessage(
                                        AdbProtocol.A_AUTH,
                                        AdbProtocol.AUTH_RSAPUBLICKEY,
                                        0,
                                        keyPair.authPublicKeyPayload(),
                                    ),
                                )
                                onState(AdbConnectionState.WaitingForApproval)
                            }
                        }
                    }
                    // Android 11+ wireless debugging: answer STLS, secure the socket, then the box sends its CNXN.
                    AdbProtocol.A_STLS -> {
                        if (tls || signatureSent) throw AdbException.ProtocolError("Unexpected STLS.")
                        transport.send(AdbMessage(AdbProtocol.A_STLS, AdbProtocol.STLS_VERSION, 0))
                        transport.upgradeToTls(keyPair, timeouts.handshake)
                        tls = true
                    }
                    else -> throw AdbException.ProtocolError(
                        "Unexpected ${AdbProtocol.commandName(message.command)} during the handshake.",
                    )
                }
            }
        }
    }
}
