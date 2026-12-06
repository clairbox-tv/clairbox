package tv.clairbox.core.recipes

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.io.TempDir
import tv.clairbox.core.testing.FakeBox
import java.io.File
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class JournalTest {
    @TempDir
    lateinit var dir: File

    private val time = Instant.parse("2026-11-27T12:00:00Z")

    private fun entry(id: String, undo: UndoAction, status: JournalStatus) =
        JournalEntry(id, time, "r", "change $id", undo, status)

    @Test
    fun `file journal keeps first-written order and the latest status of each id`() = runTest {
        val store = FileJournalStore(dir)
        store.append("abc123", entry("1", EnablePackageUndo("com.example.a"), JournalStatus.PENDING))
        store.append("abc123", entry("2", RestoreSettingUndo("global", "private_dns_mode", null), JournalStatus.DONE))
        store.append("abc123", entry("1", EnablePackageUndo("com.example.a"), JournalStatus.DONE))
        store.append("other1", entry("3", UninstallPackageUndo("org.videolan.vlc"), JournalStatus.DONE))

        val read = FileJournalStore(dir).read("abc123")

        assertEquals(listOf("1", "2"), read.map { it.id })
        assertEquals(listOf(JournalStatus.DONE, JournalStatus.DONE), read.map { it.status })
        assertEquals(RestoreSettingUndo("global", "private_dns_mode", null), read[1].undo)
        assertEquals(listOf("abc123", "other1"), store.deviceIds())
        assertEquals(emptyList(), store.read("unknown"))
    }

    @Test
    fun `lines use the desktop app's JSON shape`() = runTest {
        FileJournalStore(dir).append("abc123", entry("1", EnablePackageUndo("com.example.a"), JournalStatus.PENDING))

        val line = File(dir, "abc123.jsonl").readText().trim()

        assertEquals(
            """{"id":"1","time":"2026-11-27T12:00:00Z","recipeId":"r","description":"change 1",""" +
                """"undo":{"undo":"enable-package","package":"com.example.a"},"status":"pending"}""",
            line,
        )
    }

    @Test
    fun `a line written by the desktop app is read`() = runTest {
        File(dir, "abc123.jsonl").writeText(
            """{"id":"9f","time":"2026-11-27T12:00:00.1234567+01:00","recipeId":"dns-adguard","description":"Set private_dns_mode to hostname",""" +
                """"undo":{"undo":"restore-setting","namespace":"global","key":"private_dns_mode","previousValue":"opportunistic"},"status":"done"}""" + "\n",
        )

        val entry = FileJournalStore(dir).read("abc123").single()

        assertEquals(RestoreSettingUndo("global", "private_dns_mode", "opportunistic"), entry.undo)
        assertEquals(Instant.parse("2026-11-27T11:00:00.1234567Z"), entry.time)
    }

    @Test
    fun `a line cut by a crash is skipped`() = runTest {
        val store = FileJournalStore(dir)
        store.append("abc123", entry("1", EnablePackageUndo("com.example.a"), JournalStatus.DONE))
        File(dir, "abc123.jsonl").appendText("""{"id":"2","time":"2026-11""")
        store.append("abc123", entry("3", EnablePackageUndo("com.example.b"), JournalStatus.DONE))

        assertEquals(listOf("1", "3"), store.read("abc123").map { it.id })
    }

    @Test
    fun `device ids that could escape the folder are refused`() = runTest {
        val store = FileJournalStore(dir)
        for (bad in listOf("../x", "ABC", "", "a/b", "a".repeat(65))) {
            assertFailsWith<IllegalArgumentException> { store.append(bad, entry("1", EnablePackageUndo("com.a.b"), JournalStatus.DONE)) }
        }
        assertEquals(0, dir.listFiles()!!.size)
    }

    @Test
    fun `memory journal collapses like the file journal`() = runTest {
        val store = MemoryJournalStore()
        store.append("abc123", entry("1", EnablePackageUndo("com.example.a"), JournalStatus.PENDING))
        store.append("abc123", entry("1", EnablePackageUndo("com.example.a"), JournalStatus.UNDONE))

        assertEquals(listOf(JournalStatus.UNDONE), store.read("abc123").map { it.status })
        assertEquals(listOf("abc123"), store.deviceIds())
    }

    @Test
    fun `device identity is the android id, or a hash of the serial`() = runTest {
        val box = FakeBox()
        box.androidId = "A1B2C3D4E5F60718"
        assertEquals("a1b2c3d4e5f60718", DeviceIdentity.resolve(box, "10.0.0.2:5555"))
        assertEquals(listOf(listOf("settings", "get", "secure", "android_id")), box.commands)

        box.androidId = "null"
        val fallback = DeviceIdentity.resolve(box, "10.0.0.2:5555")
        assertEquals(DeviceIdentity.fromSerial("10.0.0.2:5555"), fallback)
        assertEquals(32, fallback.length)
        assertTrue(fallback.startsWith("s"))
        assertTrue(DeviceIdentity.isValid(fallback))
        // SHA-256("10.0.0.2:5555"), first 31 hex digits, as the desktop app computes it.
        assertEquals("s" + sha256Hex("10.0.0.2:5555").take(31), fallback)
    }

    private fun sha256Hex(text: String): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
}
