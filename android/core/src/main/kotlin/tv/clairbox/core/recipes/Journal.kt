package tv.clairbox.core.recipes

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import tv.clairbox.core.catalog.InstantSerializer
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.time.Instant

/** What must be done to put a change back. In JSON, its kind is the `undo` member. */
@Serializable
public sealed interface UndoAction

/** Re-enables a package Clairbox disabled (`pm enable <package>`). */
@Serializable
@SerialName("enable-package")
public data class EnablePackageUndo(@SerialName("package") val packageName: String) : UndoAction

/**
 * Restores a setting (`settings put`); a null [previousValue] means the setting did not exist and is deleted
 * (`settings delete`).
 */
@Serializable
@SerialName("restore-setting")
public data class RestoreSettingUndo(val namespace: String, val key: String, val previousValue: String? = null) : UndoAction

/** Removes an app that Clairbox installed itself (it was absent before): `pm uninstall <package>`. */
@Serializable
@SerialName("uninstall-package")
public data class UninstallPackageUndo(@SerialName("package") val packageName: String) : UndoAction

/** Where a change stands. */
@Serializable
public enum class JournalStatus {
    /** Written before the change is sent: if Clairbox stops here, the change may or may not be applied. */
    @SerialName("pending")
    PENDING,

    /** Applied and checked. */
    @SerialName("done")
    DONE,

    /** The box refused it: nothing to undo. */
    @SerialName("failed")
    FAILED,

    /** Put back. */
    @SerialName("undone")
    UNDONE,
}

/**
 * One change made to a box. A later line with the same [id] replaces the status of an earlier one. The JSON shape is
 * the desktop app's (camelCase members, ISO 8601 [time]).
 */
@Serializable
public data class JournalEntry(
    val id: String,
    @Serializable(with = InstantSerializer::class) val time: Instant,
    val recipeId: String,
    val description: String,
    val undo: UndoAction,
    val status: JournalStatus,
) {
    /** True while "Undo everything" would put this change back ([JournalStatus.DONE] or [JournalStatus.PENDING]). */
    val isActive: Boolean get() = status == JournalStatus.DONE || status == JournalStatus.PENDING
}

/**
 * Per-box, append-only record of every change, kept on the phone. Boxes are named by their
 * [DeviceIdentity] id, never by an address.
 */
public interface JournalStore {
    /** Appends one line to the journal of [deviceId]. */
    public suspend fun append(deviceId: String, entry: JournalEntry)

    /** Entries in the order they were first written, each with its latest status. */
    public suspend fun read(deviceId: String): List<JournalEntry>

    /** Ids of the boxes that have a journal. */
    public suspend fun deviceIds(): List<String>
}

/** Journal kept in memory (tests, previews). */
public class MemoryJournalStore : JournalStore {
    private val lines = LinkedHashMap<String, MutableList<JournalEntry>>()
    private val lock = Mutex()

    override suspend fun append(deviceId: String, entry: JournalEntry): Unit = lock.withLock {
        lines.getOrPut(deviceId) { ArrayList() }.add(entry)
    }

    override suspend fun read(deviceId: String): List<JournalEntry> = lock.withLock {
        JournalHistory.collapse(lines[deviceId].orEmpty())
    }

    override suspend fun deviceIds(): List<String> = lock.withLock { lines.keys.toList() }
}

/**
 * Journal in JSON lines, one file per box (`<deviceId>.jsonl` in [directory]), synced to disk on each line. A line cut
 * by a crash or a power loss is skipped; the lines before and after it stay usable. All file work runs on [Dispatchers.IO].
 */
public class FileJournalStore(private val directory: File) : JournalStore {
    private val lock = Mutex()

    override suspend fun append(deviceId: String, entry: JournalEntry) {
        val file = fileFor(deviceId)
        val line = (JournalJson.encodeToString(JournalEntry.serializer(), entry) + "\n").toByteArray(Charsets.UTF_8)
        lock.withLock {
            withContext(Dispatchers.IO) {
                directory.mkdirs()
                val cut = endsWithoutNewline(file)
                FileOutputStream(file, true).use { stream ->
                    // A line cut by a crash would swallow this one: end it first, it is then skipped on reading.
                    if (cut) stream.write('\n'.code)
                    stream.write(line)
                    stream.flush()
                    stream.fd.sync()
                }
            }
        }
    }

    override suspend fun read(deviceId: String): List<JournalEntry> {
        val file = fileFor(deviceId)
        val text = lock.withLock {
            withContext(Dispatchers.IO) { if (file.isFile) file.readText(Charsets.UTF_8) else null }
        } ?: return emptyList()
        val entries = text.lineSequence().filter { it.isNotBlank() }.mapNotNull(::decode).toList()
        return JournalHistory.collapse(entries)
    }

    override suspend fun deviceIds(): List<String> = lock.withLock {
        withContext(Dispatchers.IO) {
            directory.listFiles().orEmpty()
                .filter { it.isFile && it.name.endsWith(EXTENSION) }
                .map { it.name.removeSuffix(EXTENSION) }
                .filter(DeviceIdentity::isValid)
                .sorted()
        }
    }

    private fun endsWithoutNewline(file: File): Boolean {
        if (!file.isFile || file.length() == 0L) return false
        return RandomAccessFile(file, "r").use { raf ->
            raf.seek(raf.length() - 1)
            raf.read() != '\n'.code
        }
    }

    private fun decode(line: String): JournalEntry? = try {
        JournalJson.decodeFromString(JournalEntry.serializer(), line)
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun fileFor(deviceId: String): File {
        require(DeviceIdentity.isValid(deviceId)) { "Invalid device id." }
        return File(directory, deviceId + EXTENSION)
    }

    private companion object {
        const val EXTENSION = ".jsonl"
    }
}

/** The journal's JSON settings: the undo kind is the `undo` member, unknown members are ignored. */
internal val JournalJson: Json = Json {
    classDiscriminator = "undo"
    ignoreUnknownKeys = true
    encodeDefaults = true
}

internal object JournalHistory {
    /** Keeps the first-written order and the latest line of each id. */
    fun collapse(lines: List<JournalEntry>): List<JournalEntry> {
        val latest = LinkedHashMap<String, JournalEntry>()
        for (line in lines) latest[line.id] = line
        return latest.values.toList()
    }
}
