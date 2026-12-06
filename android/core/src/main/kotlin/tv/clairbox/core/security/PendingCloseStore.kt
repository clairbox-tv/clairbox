package tv.clairbox.core.security

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant

/**
 * A box whose network ADB Clairbox opened (or found open) and has not verified closed yet. Written when a session
 * starts, removed by [AdbAccessCloser] once the ports no longer answer: if the app dies mid-session, the next launch
 * knows which box to close.
 *
 * @property host the box's address.
 * @property sessionPort the port of the session (5555 for legacy network ADB).
 * @property sdkLevel the box's API level, 0 if unknown (decides which settings the closer writes).
 * @property deviceId the box's [tv.clairbox.core.recipes.DeviceIdentity] id, if known.
 */
public data class PendingClose(
    val host: String,
    val sessionPort: Int,
    val sdkLevel: Int,
    val deviceId: String?,
    val openedAt: Instant,
)

/** Where [PendingClose] markers are kept. The app implements it on its own storage. */
public interface PendingCloseStore {
    /** Adds or replaces the marker for `marker.host`. */
    public suspend fun put(marker: PendingClose)

    /** Removes the marker for [host], if any. */
    public suspend fun remove(host: String)

    /** Every marker, oldest first. */
    public suspend fun all(): List<PendingClose>
}

/** [PendingCloseStore] in memory (tests, previews). */
public class MemoryPendingCloseStore : PendingCloseStore {
    private val markers = LinkedHashMap<String, PendingClose>()
    private val lock = Mutex()

    override suspend fun put(marker: PendingClose): Unit = lock.withLock {
        markers.remove(marker.host)
        markers[marker.host] = marker
    }

    override suspend fun remove(host: String): Unit = lock.withLock { markers.remove(host) }

    override suspend fun all(): List<PendingClose> = lock.withLock { markers.values.toList() }
}
