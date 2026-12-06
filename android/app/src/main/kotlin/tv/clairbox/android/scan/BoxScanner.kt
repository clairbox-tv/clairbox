package tv.clairbox.android.scan

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import tv.clairbox.core.security.PortProbe
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/** What a scan reports, in order: progress after each address, and each box found. */
sealed interface ScanUpdate {
    data class Progress(val done: Int, val total: Int) : ScanUpdate

    data class Found(val address: BoxAddress) : ScanUpdate
}

/**
 * Looks for boxes with network debugging on: tries a TCP connection to [port] on every address, [parallelism] at a
 * time, each for at most [timeout]. Only a TCP connect, closed at once: nothing is sent to the boxes.
 */
class BoxScanner(
    private val probe: PortProbe,
    private val parallelism: Int = DEFAULT_PARALLELISM,
    private val timeout: Duration = DEFAULT_TIMEOUT,
) {
    init {
        require(parallelism > 0) { "parallelism must be positive." }
    }

    /** Scans [hosts]. Cancel the collection to stop. Completes once every address was tried. */
    fun scan(hosts: List<String>, port: Int = BoxAddress.DEFAULT_PORT): Flow<ScanUpdate> = channelFlow {
        val total = hosts.size
        send(ScanUpdate.Progress(0, total))
        if (total == 0) return@channelFlow
        val permits = Semaphore(parallelism)
        val done = AtomicInteger(0)
        // channelFlow completes once every child coroutine is done.
        for (host in hosts) {
            launch {
                permits.withPermit {
                    if (probe.isOpen(host, port, timeout)) send(ScanUpdate.Found(BoxAddress(host, port)))
                    send(ScanUpdate.Progress(done.incrementAndGet(), total))
                }
            }
        }
    }

    companion object {
        const val DEFAULT_PARALLELISM = 64
        val DEFAULT_TIMEOUT: Duration = 300.milliseconds
    }
}
