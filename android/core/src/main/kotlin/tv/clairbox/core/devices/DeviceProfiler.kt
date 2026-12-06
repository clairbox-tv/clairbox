package tv.clairbox.core.devices

import tv.clairbox.core.adb.AdbOutputParser
import tv.clairbox.core.adb.AdbShell
import tv.clairbox.core.adb.shell

/**
 * Reads a box's properties over ADB and builds its [DeviceProfile] (port of the desktop `DeviceProfiler`). Read-only:
 * it sends, in this order, `getprop`, `pm list packages`, `pm list features`, `df -k /data` and
 * `cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME`.
 */
public class DeviceProfiler(private val adb: AdbShell) {
    /**
     * Reads the box.
     *
     * @param serial how the session names the box (`host:port`), kept in the profile.
     * @param adbWasAlreadyOpen network ADB answered on port 5555 before Clairbox asked the user to open it.
     */
    public suspend fun read(serial: String, adbWasAlreadyOpen: Boolean): DeviceProfile {
        val props = AdbOutputParser.parseGetprop(adb.shell(shell("getprop")).output)
        val packages = AdbOutputParser.parsePackages(adb.shell(shell("pm", "list", "packages")).output)
        val features = AdbOutputParser.parseFeatures(adb.shell(shell("pm", "list", "features")).output)
        val df = adb.shell(shell("df", "-k", "/data"))
        val home = adb.shell(HOME_QUERY)
        return build(serial, props, packages, features, df.output, home.output, adbWasAlreadyOpen)
    }

    public companion object {
        internal const val GOOGLE_TV_LAUNCHER = "com.google.android.apps.tv.launcherx"
        internal const val PLAY_STORE = "com.android.vending"
        internal const val LEANBACK_FEATURE = "android.software.leanback"

        private val HOME_QUERY = shell(
            "cmd", "package", "resolve-activity", "--brief",
            "-a", "android.intent.action.MAIN", "-c", "android.intent.category.HOME",
        )

        private val FIRE_OS_NAME = Regex("""^Fire OS (\d+(?:\.\d+)+)""")

        /**
         * The full Fire OS version: `ro.build.version.name` reads "Fire OS 8.1.8.5 (RS8185/3898)" while
         * `ro.build.version.fireos` only holds the major version ("8.0") on Fire OS 8.
         */
        internal fun fireOsVersion(versionName: String, fireOsProp: String): String? =
            FIRE_OS_NAME.find(versionName)?.groupValues?.get(1) ?: fireOsProp.ifEmpty { null }

        /** Pure part of [read], unit tested with recorded device output. */
        internal fun build(
            serial: String,
            props: Map<String, String>,
            packages: Set<String>,
            features: Set<String>,
            dfOutput: String,
            homeActivityOutput: String,
            adbWasAlreadyOpen: Boolean,
        ): DeviceProfile {
            fun prop(key: String) = props[key] ?: ""

            val manufacturer = prop("ro.product.manufacturer")
            val fireOs = prop("ro.build.version.fireos")
            val isAmazon = manufacturer.equals("Amazon", ignoreCase = true) || fireOs.isNotEmpty()
            val family = when {
                isAmazon -> DeviceFamily.FIRE_OS
                GOOGLE_TV_LAUNCHER in packages -> DeviceFamily.GOOGLE_TV
                LEANBACK_FEATURE in features -> DeviceFamily.ANDROID_TV
                else -> DeviceFamily.OTHER_ANDROID
            }

            val suspicions = LinkedHashSet<SuspicionSignal>()
            if ("test-keys" in prop("ro.build.tags")) suspicions += SuspicionSignal.TEST_KEYS
            if (prop("ro.adb.secure") == "0") suspicions += SuspicionSignal.ADB_WITHOUT_AUTHORIZATION
            if (!isAmazon && PLAY_STORE !in packages) suspicions += SuspicionSignal.NO_PLAY_STORE
            if (adbWasAlreadyOpen) suspicions += SuspicionSignal.ADB_ALREADY_OPEN

            val sdkText = prop("ro.build.version.sdk")
            val sdk = if (sdkText.isNotEmpty() && sdkText.all { it in '0'..'9' }) sdkText.toIntOrNull() ?: 0 else 0
            val freeKb = AdbOutputParser.parseDfAvailableKilobytes(dfOutput)

            return DeviceProfile(
                serial = serial,
                manufacturer = manufacturer,
                model = prop("ro.product.model"),
                androidVersion = prop("ro.build.version.release"),
                sdkLevel = sdk,
                family = family,
                fireOsVersion = if (isAmazon) fireOsVersion(prop("ro.build.version.name"), fireOs) else null,
                freeStorageBytes = freeKb?.let { it * 1024 },
                currentLauncher = parseHomeComponent(homeActivityOutput),
                suspicions = suspicions,
                device = prop("ro.product.device"),
            )
        }

        /**
         * The last line of `resolve-activity --brief` is "package/activity"; returns its package, or null when the
         * box names no home app.
         */
        internal fun parseHomeComponent(output: String): String? {
            val last = output.replace("\r", "").split('\n').map { it.trim() }.lastOrNull { it.isNotEmpty() }
            return if (last != null && '/' in last) last.substringBefore('/') else null
        }
    }
}
