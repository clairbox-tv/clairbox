package tv.clairbox.core.adb.pairing

import tv.clairbox.core.adb.protocol.AdbException
import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Framing of AOSP's `pairing_connection.cpp`, inside the TLS session: a 6-byte header (version 1, type, payload size
 * as a big-endian 32-bit integer) then the payload.
 */
internal object PairingPackets {
    /** `kCurrentKeyHeaderVersion`. */
    const val VERSION: Int = 1

    /** `PairingPacket.Type.SPAKE2_MSG`: the SPAKE2 message, in clear (inside TLS). */
    const val TYPE_SPAKE2_MSG: Int = 0

    /** `PairingPacket.Type.PEER_INFO`: the encrypted [PeerInfo]. */
    const val TYPE_PEER_INFO: Int = 1

    const val HEADER_SIZE: Int = 6

    /** `kMaxPeerInfoSize`: the size of the PeerInfo struct (1 type byte and 8191 data bytes). */
    const val PEER_INFO_SIZE: Int = 8192

    /** `kMaxPayloadSize`: twice the PeerInfo size. Headers announcing more (or 0) are refused, as by adbd. */
    const val MAX_PAYLOAD: Int = PEER_INFO_SIZE * 2

    /** Writes one packet and flushes. */
    fun write(output: OutputStream, type: Int, payload: ByteArray) {
        val packet = ByteBuffer.allocate(HEADER_SIZE + payload.size).order(ByteOrder.BIG_ENDIAN)
            .put(VERSION.toByte())
            .put(type.toByte())
            .putInt(payload.size)
            .put(payload)
            .array()
        output.write(packet)
        output.flush()
    }

    /**
     * Reads one packet of [expectedType], blocking.
     *
     * @throws java.io.EOFException when the box closed the connection.
     * @throws AdbException.ProtocolError for a bad version, type or size.
     */
    fun read(input: InputStream, expectedType: Int): ByteArray {
        val data = DataInputStream(input)
        val header = ByteArray(HEADER_SIZE)
        data.readFully(header)
        val buffer = ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN)
        val version = buffer.get().toInt() and 0xff
        val type = buffer.get().toInt() and 0xff
        val size = buffer.getInt(2)
        if (version != VERSION) throw AdbException.ProtocolError("Pairing packet version $version.")
        if (type != expectedType) throw AdbException.ProtocolError("Pairing packet of type $type, expected $expectedType.")
        if (size <= 0 || size > MAX_PAYLOAD) throw AdbException.ProtocolError("Pairing packet of ${size.toUInt()} bytes.")
        return ByteArray(size).also(data::readFully)
    }
}

/**
 * AOSP's `PeerInfo` struct: one type byte and up to 8191 bytes of data, zero padded to exactly 8192 bytes.
 *
 * @property type [TYPE_RSA_PUBLIC_KEY] (what the phone sends) or [TYPE_DEVICE_GUID] (what the box answers).
 * @property data the bytes before the zero padding.
 */
internal class PeerInfo(val type: Int, val data: ByteArray) {
    /** The 8192-byte struct. */
    fun encode(): ByteArray {
        // The last byte always stays 0 so the data is a C string, as adb checks with CHECK_LE(size, 8191 - 1).
        require(data.size <= PairingPackets.PEER_INFO_SIZE - 2) { "Peer info data too large." }
        val out = ByteArray(PairingPackets.PEER_INFO_SIZE)
        out[0] = type.toByte()
        data.copyInto(out, destinationOffset = 1)
        return out
    }

    /** [data] read as a NUL-terminated UTF-8 string. */
    fun text(): String = String(data, Charsets.UTF_8)

    companion object {
        /** `ADB_RSA_PUB_KEY`: the adb public key line (`base64 name`). */
        const val TYPE_RSA_PUBLIC_KEY: Int = 0

        /** `ADB_DEVICE_GUID`: the box's ADB service name (`adb-SERIAL-xxxxxx`). */
        const val TYPE_DEVICE_GUID: Int = 1

        /** Parses the 8192-byte struct; data stops at the first NUL. */
        fun decode(bytes: ByteArray): PeerInfo {
            if (bytes.size != PairingPackets.PEER_INFO_SIZE) {
                throw AdbException.ProtocolError("Peer info of ${bytes.size} bytes.")
            }
            var end = 1
            while (end < bytes.size && bytes[end] != 0.toByte()) end++
            return PeerInfo(bytes[0].toInt() and 0xff, bytes.copyOfRange(1, end))
        }
    }
}
