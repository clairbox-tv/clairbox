package tv.clairbox.core.adb.pairing

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.bouncycastle.crypto.InvalidCipherTextException
import tv.clairbox.core.adb.protocol.AdbException
import tv.clairbox.core.adb.protocol.AdbKeyPair
import tv.clairbox.core.adb.protocol.AdbKeyStore
import tv.clairbox.core.adb.protocol.AdbTimeouts
import tv.clairbox.core.adb.protocol.AdbTls
import tv.clairbox.core.adb.protocol.AdbTransport
import tv.clairbox.core.adb.protocol.loadOrCreate
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.EOFException
import java.io.IOException
import java.net.Socket
import java.net.SocketTimeoutException

/**
 * What the box answered at the end of a successful pairing.
 *
 * @property deviceGuid the box's wireless debugging service name (`adb-SERIAL-xxxxxx`, the name it announces over
 *   mDNS as `_adb-tls-connect._tcp`), or null when the box sent another kind of information.
 */
public data class PairedDevice(val deviceGuid: String?)

/**
 * `adb pair host:port code` in pure Kotlin: Android 11+ "Wireless debugging > Pair device with pairing code".
 *
 * The exchange, as AOSP's `pairing_connection` and `pairing_auth`:
 * 1. TCP to the pairing port the TV shows, then TLS 1.3 with a self-signed certificate made from the phone's ADB key
 *    (the box accepts any certificate here);
 * 2. both sides export 64 bytes of keying material from TLS (label `adb-label\0`) and append them to the code, so a
 *    man in the middle with two TLS sessions cannot relay the exchange;
 * 3. SPAKE2 (BoringSSL's, see [Spake2]): the phone is alice (`adb pair client\0`), the box is bob
 *    (`adb pair server\0`); each sends its 32-byte message in a SPAKE2_MSG packet;
 * 4. each side encrypts its PeerInfo with AES-128-GCM keyed from the SPAKE2 key ([PairingCipher]); the phone sends
 *    its public key line (type ADB_RSA_PUB_KEY), the box its GUID (type ADB_DEVICE_GUID). A wrong code makes the
 *    decryption fail on both sides.
 *
 * After a successful pairing the box trusts the key: [tv.clairbox.core.adb.protocol.AdbConnection.connect] to the
 * "IP address & port" of the Wireless debugging screen then works without any prompt.
 */
public object AdbPairing {
    /** Number of digits of the code shown by the TV. */
    public const val CODE_LENGTH: Int = 6

    /** SPAKE2 name of the client, NUL included (`sizeof(kClientName)` in AOSP). */
    internal val CLIENT_NAME: ByteArray = "adb pair client\u0000".toByteArray(Charsets.US_ASCII)

    /** SPAKE2 name of the device, NUL included. */
    internal val SERVER_NAME: ByteArray = "adb pair server\u0000".toByteArray(Charsets.US_ASCII)

    /** TLS exporter label, NUL included (`sizeof(kExportedKeyLabel)` in AOSP). */
    internal const val EXPORTER_LABEL: String = "adb-label\u0000"

    /** Bytes of keying material appended to the code. */
    internal const val EXPORTED_KEY_SIZE: Int = 64

    /**
     * Pairs this phone's key (from [keyStore], created and saved on first use) with the box listening for pairing at
     * [host]:[port], using the [code] shown on the TV.
     *
     * [AdbTimeouts.connect] bounds the TCP connection and [AdbTimeouts.handshake] each wait for the box. Cancelling
     * the coroutine closes the socket.
     *
     * @throws AdbException.ConnectionRefused nothing listens on [port]: the pairing dialog is closed on the TV.
     * @throws AdbException.Unreachable the box cannot be reached.
     * @throws AdbException.Timeout the box stopped answering.
     * @throws AdbException.PairingFailed the code is wrong ([AdbException.PairingFailed.wrongCode]) or the TLS
     *   session could not be set up.
     * @throws AdbException.ProtocolError the box sent something unexpected.
     * @throws AdbException.ConnectionLost the connection dropped during the exchange.
     * @throws IllegalArgumentException when [code] is empty.
     */
    public suspend fun pair(
        host: String,
        port: Int,
        code: String,
        keyStore: AdbKeyStore,
        timeouts: AdbTimeouts = AdbTimeouts(),
    ): PairedDevice {
        require(code.isNotEmpty()) { "Empty pairing code." }
        val keyPair = withContext(Dispatchers.IO) { keyStore.loadOrCreate() }
        val socket = withContext(Dispatchers.IO) { AdbTransport.connectSocket(host, port, timeouts.connect) }
        return coroutineScope {
            // Blocking socket I/O does not see cancellation: closing the socket ends it.
            val closer = launch {
                try {
                    awaitCancellation()
                } finally {
                    runCatching { socket.close() }
                }
            }
            try {
                withContext(Dispatchers.IO) { exchange(socket, code.toByteArray(Charsets.UTF_8), keyPair, timeouts) }
            } finally {
                closer.cancel()
                runCatching { socket.close() }
            }
        }
    }

    /** The whole exchange on a connected [socket], blocking. */
    private fun exchange(socket: Socket, code: ByteArray, keyPair: AdbKeyPair, timeouts: AdbTimeouts): PairedDevice {
        socket.soTimeout = timeouts.handshake.inWholeMilliseconds.toInt().coerceAtLeast(1)
        val tls = try {
            AdbTls.connect(
                BufferedInputStream(socket.getInputStream()),
                BufferedOutputStream(socket.getOutputStream()),
                keyPair,
                EXPORTER_LABEL,
                EXPORTED_KEY_SIZE,
            )
        } catch (_: SocketTimeoutException) {
            throw AdbException.Timeout("pairing TLS handshake")
        } catch (e: EOFException) {
            throw AdbException.ConnectionLost(e)
        } catch (e: IOException) {
            throw AdbException.PairingFailed(wrongCode = false, detail = "TLS handshake failed.", cause = e)
        }
        try {
            val exported = checkNotNull(tls.exportedKeyingMaterial)
            val password = code + exported
            val spake = Spake2(Spake2.Role.ALICE, CLIENT_NAME, SERVER_NAME)
            val ourMessage = spake.generateMessage(password)
            password.fill(0)
            exported.fill(0)

            PairingPackets.write(tls.output, PairingPackets.TYPE_SPAKE2_MSG, ourMessage)
            val theirMessage = PairingPackets.read(tls.input, PairingPackets.TYPE_SPAKE2_MSG)
            if (theirMessage.size != Spake2.MESSAGE_SIZE) {
                throw AdbException.ProtocolError("SPAKE2 message of ${theirMessage.size} bytes.")
            }
            val key = try {
                spake.processMessage(theirMessage)
            } catch (e: IllegalArgumentException) {
                throw AdbException.ProtocolError("Invalid SPAKE2 message.", e)
            }
            val cipher = PairingCipher(key)
            key.fill(0)

            val ourInfo = PeerInfo(PeerInfo.TYPE_RSA_PUBLIC_KEY, keyPair.publicKeyLine().toByteArray(Charsets.US_ASCII))
            PairingPackets.write(tls.output, PairingPackets.TYPE_PEER_INFO, cipher.encrypt(ourInfo.encode()))
            val sealed = PairingPackets.read(tls.input, PairingPackets.TYPE_PEER_INFO)
            val plain = try {
                cipher.decrypt(sealed)
            } catch (e: InvalidCipherTextException) {
                throw AdbException.PairingFailed(wrongCode = true, detail = "Wrong pairing code.", cause = e)
            }
            val theirInfo = PeerInfo.decode(plain)
            return PairedDevice(if (theirInfo.type == PeerInfo.TYPE_DEVICE_GUID) theirInfo.text() else null)
        } catch (_: SocketTimeoutException) {
            throw AdbException.Timeout("pairing")
        } catch (e: IOException) {
            throw AdbException.ConnectionLost(e)
        } finally {
            tls.close()
        }
    }
}
