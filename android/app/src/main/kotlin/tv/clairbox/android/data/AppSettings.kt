package tv.clairbox.android.data

/** A box this phone connected to, so that History and the scan can show its name. Never sent anywhere. */
data class KnownBox(val deviceId: String, val name: String, val host: String, val port: Int)

/** Small settings of the app. */
interface AppSettings {
    /** The welcome text and its disclaimer were accepted once. */
    var welcomeAccepted: Boolean

    /** Boxes seen before, by device id. */
    fun knownBoxes(): Map<String, KnownBox>

    /** Remembers [box] (replaces the entry with the same device id). */
    fun rememberBox(box: KnownBox)
}

/** [AppSettings] in memory (tests, previews). */
class MemoryAppSettings(override var welcomeAccepted: Boolean = false) : AppSettings {
    private val boxes = LinkedHashMap<String, KnownBox>()

    @Synchronized
    override fun knownBoxes(): Map<String, KnownBox> = LinkedHashMap(boxes)

    @Synchronized
    override fun rememberBox(box: KnownBox) {
        boxes[box.deviceId] = box
    }
}
