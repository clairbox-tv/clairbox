package tv.clairbox.core.recipes

import tv.clairbox.core.adb.AdbShell
import tv.clairbox.core.adb.shell
import java.security.MessageDigest

/** A stable id for a box, used to name its journal. Never sent anywhere. */
public object DeviceIdentity {
    private val ID_PATTERN = Regex("^[0-9a-z]{1,64}$")

    /**
     * The box's `android_id` (`settings get secure android_id`, lower case), or [fromSerial] when the box hides it.
     */
    public suspend fun resolve(adb: AdbShell, serial: String): String {
        val result = adb.shell(shell("settings", "get", "secure", "android_id"))
        val value = result.output.trim().lowercase()
        return if (result.succeeded && value != "null" && isValid(value)) value else fromSerial(serial)
    }

    /** Fallback when the box hides its android_id: a hash of the serial (stable for an address). */
    public fun fromSerial(serial: String): String {
        val hash = MessageDigest.getInstance("SHA-256").digest(serial.toByteArray(Charsets.UTF_8))
        return "s" + hash.joinToString("") { "%02x".format(it) }.take(31)
    }

    /** True for an id that can name a journal file: 1 to 64 lower-case letters and digits. */
    public fun isValid(id: String?): Boolean = id != null && ID_PATTERN.matches(id)
}
