package tv.clairbox.android.scan

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.clairbox.core.security.PortProbe
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/** A [PortProbe] answering with [open]. */
class FakeProbe(private val open: suspend (host: String, port: Int, timeout: Duration) -> Boolean) : PortProbe {
    override suspend fun isOpen(host: String, port: Int, timeout: Duration): Boolean = open(host, port, timeout)
}

class BoxScannerTest {
    @Test
    fun `reports every address and each box found`() = runTest {
        val probe = FakeProbe { host, port, _ -> port == 5555 && (host == "192.168.1.20" || host == "192.168.1.31") }
        val hosts = (1..40).map { "192.168.1.$it" }

        val updates = BoxScanner(probe, parallelism = 8).scan(hosts).toList()

        val found = updates.filterIsInstance<ScanUpdate.Found>().map { it.address }.toSet()
        assertEquals(setOf(BoxAddress("192.168.1.20"), BoxAddress("192.168.1.31")), found)
        val progress = updates.filterIsInstance<ScanUpdate.Progress>()
        assertEquals(ScanUpdate.Progress(0, 40), progress.first())
        assertEquals(ScanUpdate.Progress(40, 40), progress.last())
        assertEquals(41, progress.size)
    }

    @Test
    fun `never runs more probes at once than allowed`() = runTest {
        val running = AtomicInteger(0)
        val peak = AtomicInteger(0)
        val probe = FakeProbe { _, _, timeout ->
            assertEquals(300.milliseconds, timeout)
            peak.accumulateAndGet(running.incrementAndGet()) { a, b -> maxOf(a, b) }
            delay(10)
            running.decrementAndGet()
            false
        }

        BoxScanner(probe, parallelism = 4).scan((1..30).map { "10.0.0.$it" }).toList()

        assertTrue("peak ${peak.get()}", peak.get() in 1..4)
    }

    @Test
    fun `an empty list completes at once`() = runTest {
        val updates = BoxScanner(FakeProbe { _, _, _ -> true }).scan(emptyList()).toList()
        assertEquals(listOf<ScanUpdate>(ScanUpdate.Progress(0, 0)), updates)
    }
}
