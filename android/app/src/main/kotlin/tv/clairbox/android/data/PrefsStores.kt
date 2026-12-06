package tv.clairbox.android.data

import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import tv.clairbox.core.catalog.CatalogVersionStorage
import tv.clairbox.core.recipes.DeviceIdentity
import tv.clairbox.core.security.PendingClose
import tv.clairbox.core.security.PendingCloseStore
import java.time.Instant

/** [AppSettings] in SharedPreferences. */
class PrefsAppSettings(private val prefs: SharedPreferences) : AppSettings {
    override var welcomeAccepted: Boolean
        get() = prefs.getBoolean(KEY_WELCOME, false)
        set(value) = prefs.edit { putBoolean(KEY_WELCOME, value) }

    override fun knownBoxes(): Map<String, KnownBox> {
        val boxes = LinkedHashMap<String, KnownBox>()
        for ((key, value) in prefs.all) {
            if (!key.startsWith(BOX_PREFIX) || value !is String) continue
            val id = key.removePrefix(BOX_PREFIX)
            val parts = value.split(SEPARATOR)
            if (!DeviceIdentity.isValid(id) || parts.size != 3) continue
            val port = parts[2].toIntOrNull() ?: continue
            boxes[id] = KnownBox(id, parts[0], parts[1], port)
        }
        return boxes
    }

    override fun rememberBox(box: KnownBox) {
        if (!DeviceIdentity.isValid(box.deviceId)) return
        val name = box.name.replace(SEPARATOR, " ")
        prefs.edit { putString(BOX_PREFIX + box.deviceId, listOf(name, box.host, box.port.toString()).joinToString(SEPARATOR)) }
    }

    private companion object {
        const val KEY_WELCOME = "welcome_accepted"
        const val BOX_PREFIX = "box."
        const val SEPARATOR = "\u001f"
    }
}

/** The highest accepted catalog version, in SharedPreferences. */
class PrefsCatalogVersionStorage(private val prefs: SharedPreferences) : CatalogVersionStorage {
    override fun read(): Int = prefs.getInt(KEY, 0)

    override fun write(version: Int) {
        prefs.edit(commit = true) { putInt(KEY, version) }
    }

    private companion object {
        const val KEY = "catalog_version"
    }
}

/**
 * [PendingCloseStore] in SharedPreferences: one entry per box address, written synchronously so that a marker
 * survives the app being killed right after a connection.
 */
class PrefsPendingCloseStore(private val prefs: SharedPreferences) : PendingCloseStore {
    private val lock = Mutex()

    override suspend fun put(marker: PendingClose): Unit = lock.withLock {
        withContext(Dispatchers.IO) {
            val value = listOf(
                marker.sessionPort.toString(),
                marker.sdkLevel.toString(),
                marker.deviceId.orEmpty(),
                marker.openedAt.toEpochMilli().toString(),
            ).joinToString(SEPARATOR)
            prefs.edit(commit = true) { putString(PREFIX + marker.host, value) }
        }
    }

    override suspend fun remove(host: String): Unit = lock.withLock {
        withContext(Dispatchers.IO) { prefs.edit(commit = true) { remove(PREFIX + host) } }
    }

    override suspend fun all(): List<PendingClose> = lock.withLock {
        withContext(Dispatchers.IO) {
            prefs.all.mapNotNull { (key, value) ->
                if (!key.startsWith(PREFIX) || value !is String) return@mapNotNull null
                val parts = value.split(SEPARATOR)
                if (parts.size != 4) return@mapNotNull null
                val port = parts[0].toIntOrNull() ?: return@mapNotNull null
                val sdk = parts[1].toIntOrNull() ?: return@mapNotNull null
                val openedAt = parts[3].toLongOrNull()?.let(Instant::ofEpochMilli) ?: return@mapNotNull null
                PendingClose(key.removePrefix(PREFIX), port, sdk, parts[2].ifEmpty { null }, openedAt)
            }.sortedBy { it.openedAt }
        }
    }

    private companion object {
        const val PREFIX = "pending."
        const val SEPARATOR = "|"
    }
}
