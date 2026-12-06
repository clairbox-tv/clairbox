package tv.clairbox.core.adb.protocol

import java.io.DataInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Constants of the ADB transport protocol (`system/core/adb/protocol.txt` in AOSP). */
internal object AdbProtocol {
    const val A_SYNC: Int = 0x434e5953
    const val A_CNXN: Int = 0x4e584e43
    const val A_AUTH: Int = 0x48545541
    const val A_OPEN: Int = 0x4e45504f
    const val A_OKAY: Int = 0x59414b4f
    const val A_CLSE: Int = 0x45534c43
    const val A_WRTE: Int = 0x45545257
    const val A_STLS: Int = 0x534c5453

    /** Version carried by A_STLS (`A_STLS_VERSION`), in the box's request and in our answer. */
    const val STLS_VERSION: Int = 0x01000000

    /** Protocol version sent in our CNXN. From this version on, peers may skip the data checksum. */
    const val VERSION: Int = 0x01000001

    /** The largest payload we announce and ever send, whatever the box allows. */
    const val MAX_PAYLOAD: Int = 256 * 1024

    /** Payload limit until the box's CNXN tells us its own. */
    const val MAX_PAYLOAD_BEFORE_CNXN: Int = 4096

    /** Sanity limit on what we accept from the box (recent adbd announces up to 1 MiB). */
    const val MAX_INCOMING_PAYLOAD: Int = 1024 * 1024

    const val HEADER_SIZE: Int = 24

    const val AUTH_TOKEN: Int = 1
    const val AUTH_SIGNATURE: Int = 2
    const val AUTH_RSAPUBLICKEY: Int = 3

    /** Size of the random token adbd asks us to sign. */
    const val AUTH_TOKEN_SIZE: Int = 20

    /** Banner of our CNXN: we are a host and understand shell protocol v2. */
    const val HOST_BANNER: String = "host::features=shell_v2,cmd"

    fun commandName(command: Int): String = when (command) {
        A_SYNC -> "SYNC"
        A_CNXN -> "CNXN"
        A_AUTH -> "AUTH"
        A_OPEN -> "OPEN"
        A_OKAY -> "OKAY"
        A_CLSE -> "CLSE"
        A_WRTE -> "WRTE"
        A_STLS -> "STLS"
        else -> "0x%08x".format(command)
    }
}

/**
 * One ADB message: a 24-byte little-endian header (command, arg0, arg1, data length, data checksum, magic) followed
 * by [payload].
 */
internal class AdbMessage(
    val command: Int,
    val arg0: Int,
    val arg1: Int,
    val payload: ByteArray = EMPTY,
) {
    /** Header and payload, ready to write. The checksum is always filled in, even though recent peers ignore it. */
    fun encode(): ByteArray {
        val buffer = ByteBuffer.allocate(AdbProtocol.HEADER_SIZE + payload.size).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putInt(command)
        buffer.putInt(arg0)
        buffer.putInt(arg1)
        buffer.putInt(payload.size)
        buffer.putInt(checksum(payload))
        buffer.putInt(command xor -1)
        buffer.put(payload)
        return buffer.array()
    }

    override fun toString(): String =
        "${AdbProtocol.commandName(command)}(arg0=$arg0, arg1=$arg1, ${payload.size} bytes)"

    companion object {
        val EMPTY: ByteArray = ByteArray(0)

        /** The legacy data check: the sum of all payload bytes, unsigned. */
        fun checksum(data: ByteArray): Int = data.sumOf { it.toInt() and 0xff }

        /**
         * Reads one message, blocking.
         *
         * @throws java.io.EOFException when the stream ends.
         * @throws AdbException.ProtocolError when the header is malformed or the payload too large.
         */
        fun read(input: InputStream, maxPayload: Int = AdbProtocol.MAX_INCOMING_PAYLOAD): AdbMessage {
            val data = DataInputStream(input)
            val header = ByteArray(AdbProtocol.HEADER_SIZE)
            data.readFully(header)
            val buffer = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            val command = buffer.int
            val arg0 = buffer.int
            val arg1 = buffer.int
            val length = buffer.int
            val check = buffer.int
            val magic = buffer.int
            if (magic != command xor -1) {
                throw AdbException.ProtocolError("Bad magic for ${AdbProtocol.commandName(command)}.")
            }
            if (length < 0 || length > maxPayload) {
                throw AdbException.ProtocolError("Payload of ${length.toUInt()} bytes is over the $maxPayload limit.")
            }
            val payload = if (length == 0) EMPTY else ByteArray(length).also(data::readFully)
            // Peers at version 0x01000001 and later may send 0 instead of the checksum; older ones always send it.
            if (check != 0 && check != checksum(payload)) {
                throw AdbException.ProtocolError("Bad data checksum for ${AdbProtocol.commandName(command)}.")
            }
            return AdbMessage(command, arg0, arg1, payload)
        }
    }
}
