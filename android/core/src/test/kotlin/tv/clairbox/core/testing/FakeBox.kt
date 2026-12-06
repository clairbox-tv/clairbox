package tv.clairbox.core.testing

import tv.clairbox.core.adb.AdbSession
import tv.clairbox.core.adb.ShellResult
import tv.clairbox.core.adb.ShellToken
import tv.clairbox.core.adb.toCommandLine

/**
 * A box with state: installed and disabled packages, settings, getprop values. Answers like Android does, and
 * records every command as the exact token list it received (port of the desktop tests' `FakeBox`).
 */
class FakeBox : AdbSession {
    val installed = LinkedHashSet<String>()
    val disabled = LinkedHashSet<String>()

    /** Settings as "namespace/key" to value. */
    val settings = LinkedHashMap<String, String>()

    /** Every shell command, as sent. */
    val commands = ArrayList<List<String>>()

    /** Shell commands, `usb:` switches and the close, in order, as text. */
    val events = ArrayList<String>()

    /** Commands whose line starts with this are refused. */
    var failOn: String? = null

    val homeApps = mutableListOf("com.google.android.tvlauncher")
    val settingsApps = mutableListOf("com.android.tv.settings")
    val inputApps = mutableListOf<String>()
    val tvInputDrivers = HashSet<String>()

    var internet = true

    /** Internet comes back only after this many failed checks (a private DNS that validates late). */
    var internetFailuresFirst = 0

    /** The network drops ping replies (emulators, some routers): names still resolve. */
    var dropsPing = false

    /** No store app answers market:// links (emulator images without Google Play). */
    var noStoreApp = false

    /** Apps with a phone launcher entry only (no LEANBACK_LAUNCHER activity). */
    val noLeanbackLauncher = HashSet<String>()

    /** getprop values; empty means the box tells nothing. */
    val props = LinkedHashMap<String, String>()
    val features = ArrayList<String>()

    /** Whether the box really resolves through its private DNS once set (false: Fire TV style). */
    var honorsPrivateDns = true

    /** Names the private DNS blocks (answer 0.0.0.0). */
    val blockedByDns = hashSetOf("doubleclick.net", "googleadservices.com", "malware.testcategory.com")

    /** Names the home network already blocks, whatever the box's DNS. */
    val blockedByNetwork = HashSet<String>()

    /** `settings get secure android_id` answer. */
    var androidId: String = "null"

    /** The session drops at this command line prefix (the box closing the connection). */
    var dropOn: String? = null

    var closed = false
        private set

    val commandLines: List<String> get() = commands.map { it.joinToString(" ") }

    override suspend fun shell(command: List<ShellToken>): ShellResult {
        check(!closed) { "Session closed." }
        val w = command.map { it.value }
        val text = command.toCommandLine()
        commands += w
        events += text
        if (dropOn?.let(text::startsWith) == true) throw tv.clairbox.core.adb.protocol.AdbException.ConnectionLost()
        if (failOn?.let(text::startsWith) == true) return ShellResult(1, "Error: refused")
        return ShellResult(0, answer(w))
    }

    override suspend fun switchToUsb(): ShellResult {
        events += "usb:"
        return ShellResult(null, "restarting in USB mode\n")
    }

    override fun close() {
        events += "close"
        closed = true
    }

    private fun answer(w: List<String>): String {
        fun starts(vararg prefix: String) = w.size >= prefix.size && w.subList(0, prefix.size) == prefix.toList()
        return when {
            w == listOf("getprop") -> props.entries.joinToString("\n") { "[${it.key}]: [${it.value}]" }
            w == listOf("pm", "list", "features") -> features.joinToString("\n") { "feature:$it" }
            w == listOf("pm", "list", "packages") -> installed.joinToString("\n") { "package:$it" }
            w == listOf("pm", "list", "packages", "-d") -> disabled.joinToString("\n") { "package:$it" }
            starts("cmd", "package", "resolve-activity") ->
                if (homeApps.isEmpty()) "No activity found" else "priority=0 preferredOrder=0 match=0x108000\n${homeApps[0]}/.Main"
            w.size == 6 && starts("ping", "-c", "1", "-W", "3") -> {
                val host = w[5]
                val filtered = honorsPrivateDns && settings["global/private_dns_mode"] == "hostname"
                if ((filtered && host in blockedByDns) || host in blockedByNetwork) {
                    "PING $host (0.0.0.0) 56(84) bytes of data.\n64 bytes from 0.0.0.0: icmp_seq=1"
                } else {
                    "PING $host (142.250.1.1) 56(84) bytes of data.\n64 bytes from 142.250.1.1: icmp_seq=1"
                }
            }
            w.size == 3 && starts("pm", "path") -> if (w[2] in installed) "package:/data/app/${w[2]}/base.apk" else ""
            w.size == 5 && starts("pm", "list", "packages", "-d") -> if (w[4] in disabled) "package:${w[4]}" else ""
            w.size == 5 && starts("pm", "disable-user", "--user", "0") -> {
                disabled += w[4]
                "Package ${w[4]} new state: disabled-user"
            }
            w.size == 3 && starts("pm", "enable") -> {
                disabled -= w[2]
                "Package ${w[2]} new state: enabled"
            }
            w.size == 3 && starts("pm", "uninstall") ->
                if (installed.remove(w[2])) "Success" else "Failure [DELETE_FAILED_INTERNAL_ERROR]"
            w == listOf("settings", "get", "secure", "android_id") -> androidId
            w.size == 4 && starts("settings", "get") -> settings["${w[2]}/${w[3]}"] ?: "null"
            w.size == 5 && starts("settings", "put") -> {
                settings["${w[2]}/${w[3]}"] = w[4]
                ""
            }
            w.size == 4 && starts("settings", "delete") -> {
                settings.remove("${w[2]}/${w[3]}")
                "Deleted 1 rows"
            }
            starts("cmd", "package", "query-activities", "--brief", "-a", "android.intent.action.MAIN") -> handlers(homeApps)
            starts("cmd", "package", "query-activities", "--brief", "-a", "android.intent.action.VIEW") -> handlers(inputApps)
            w == listOf("cmd", "package", "query-activities", "--brief", "-a", "android.settings.SETTINGS") -> handlers(settingsApps)
            w.size == 3 && starts("dumpsys", "package") -> {
                val p = w[2]
                if (p in installed) {
                    "Packages:\n  Package [$p] (1a2b3c):\n    requested permissions:\n      android.permission.INTERNET\n" +
                        (if (p in tvInputDrivers) "      android.permission.TV_INPUT_HARDWARE\n" else "")
                } else {
                    "Unable to find package: $p"
                }
            }
            starts("ping") -> when {
                internetFailuresFirst > 0 -> {
                    internetFailuresFirst--
                    "ping: unknown host connectivitycheck.gstatic.com"
                }
                internet && dropsPing ->
                    "PING connectivitycheck.gstatic.com (142.250.1.94) 56(84) bytes of data.\n\n--- ping statistics ---\n" +
                        "1 packets transmitted, 0 received, 100% packet loss"
                internet -> "64 bytes from 142.250.1.1: icmp_seq=1 ttl=117 time=8 ms"
                else -> "ping: unknown host connectivitycheck.gstatic.com"
            }
            w.size == 6 && starts("monkey", "-p") && w[3] == "-c" && w[5] == "1" -> {
                val p = w[2]
                val launchable = p in installed &&
                    (w[4] != "android.intent.category.LEANBACK_LAUNCHER" || p !in noLeanbackLauncher)
                if (launchable) ":Monkey: seed=1 count=1\nEvents injected: 1" else "** No activities found to run, monkey aborted."
            }
            starts("am", "start") ->
                if (noStoreApp) {
                    "Starting: Intent { act=android.intent.action.VIEW }\n" +
                        "Error: Activity not started, unable to resolve Intent { act=android.intent.action.VIEW }"
                } else {
                    "Starting: Intent { act=android.intent.action.VIEW }"
                }
            else -> ""
        }
    }

    private fun handlers(apps: List<String>): String =
        if (apps.isEmpty()) {
            "No activities found"
        } else {
            apps.joinToString("\n") { "priority=0 preferredOrder=0 match=0x108000 specificIndex=-1 isDefault=true\n$it/.Main" }
        }
}
