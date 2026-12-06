package tv.clairbox.core.security

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.time.Duration

/** Checks whether a TCP port accepts connections. */
public fun interface PortProbe {
    /** True when [host]:[port] accepts a TCP connection within [timeout]. Never throws for network errors. */
    public suspend fun isOpen(host: String, port: Int, timeout: Duration): Boolean
}

/** [PortProbe] with a plain [Socket] connect, on [Dispatchers.IO]. The connection is closed at once; nothing is sent. */
public class TcpPortProbe : PortProbe {
    override suspend fun isOpen(host: String, port: Int, timeout: Duration): Boolean = withContext(Dispatchers.IO) {
        try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), timeout.inWholeMilliseconds.coerceIn(1, Int.MAX_VALUE.toLong()).toInt())
                socket.isConnected
            }
        } catch (_: IOException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
    }
}
