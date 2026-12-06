package tv.clairbox.core.adb.protocol

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The shell v2 protocol, carried inside the WRTE payloads of a `shell,v2,…` stream: each packet is a 1-byte id, a
 * 4-byte little-endian length and the data. Packets may be split across WRTE messages.
 */
internal object ShellV2 {
    const val ID_STDIN: Int = 0
    const val ID_STDOUT: Int = 1
    const val ID_STDERR: Int = 2
    const val ID_EXIT: Int = 3
    const val ID_CLOSE_STDIN: Int = 4
    const val ID_WINDOW_SIZE: Int = 5

    private const val HEADER_SIZE = 5

    /** One decoded packet. */
    class Packet(val id: Int, val data: ByteArray)

    /** Encodes one packet. */
    fun packet(id: Int, data: ByteArray = AdbMessage.EMPTY): ByteArray =
        ByteBuffer.allocate(HEADER_SIZE + data.size).order(ByteOrder.LITTLE_ENDIAN)
            .put(id.toByte())
            .putInt(data.size)
            .put(data)
            .array()

    /** Reassembles packets from WRTE payloads, whatever their boundaries. Not thread-safe. */
    class Decoder {
        private var pending = ByteArray(0)

        /** Adds the next chunk and returns the packets it completes. */
        fun feed(chunk: ByteArray): List<Packet> {
            pending += chunk
            val packets = ArrayList<Packet>()
            var offset = 0
            while (pending.size - offset >= HEADER_SIZE) {
                val buffer = ByteBuffer.wrap(pending, offset, HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN)
                val id = buffer.get().toInt() and 0xff
                val length = buffer.int
                if (length < 0 || length > AdbProtocol.MAX_INCOMING_PAYLOAD) {
                    throw AdbException.ProtocolError("Shell packet of ${length.toUInt()} bytes is too large.")
                }
                if (pending.size - offset - HEADER_SIZE < length) break
                val start = offset + HEADER_SIZE
                packets += Packet(id, pending.copyOfRange(start, start + length))
                offset = start + length
            }
            pending = pending.copyOfRange(offset, pending.size)
            return packets
        }
    }

    /** Accumulates the text output of a command (stdout and stderr, in arrival order). */
    class Output {
        private val bytes = ByteArrayOutputStream()

        fun append(data: ByteArray) {
            bytes.write(data, 0, data.size)
        }

        fun text(): String = bytes.toString(Charsets.UTF_8.name())
    }
}
