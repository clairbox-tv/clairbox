package tv.clairbox.core.devices

/** The family of operating system on the box. */
public enum class DeviceFamily {
    /** Google TV (Android TV with the Google TV home screen). */
    GOOGLE_TV,

    /** Android TV (leanback) without Google TV. */
    ANDROID_TV,

    /** Amazon Fire TV running Fire OS (Android based). */
    FIRE_OS,

    /** Android, but not a TV device (phone, tablet, generic AOSP box). */
    OTHER_ANDROID,
}

/** Weak signals that the box may have been tampered with. Shown with care, never as a verdict. */
public enum class SuspicionSignal {
    /** Build signed with public test keys (`ro.build.tags=test-keys`). */
    TEST_KEYS,

    /** ADB does not require authorization (`ro.adb.secure=0`). */
    ADB_WITHOUT_AUTHORIZATION,

    /** Not an Amazon device, yet no Google Play Store: often an uncertified box. */
    NO_PLAY_STORE,

    /** Network ADB was already open before Clairbox touched the box. */
    ADB_ALREADY_OPEN,
}

/**
 * What Clairbox knows about a connected box, read by [DeviceProfiler] (port of the desktop `DeviceProfile`).
 *
 * @property serial how the session names the box: `host:port` on the phone.
 * @property sdkLevel `ro.build.version.sdk`, 0 when unknown.
 * @property fireOsVersion the full Fire OS version (`8.1.8.5`) on Fire TV, else null.
 * @property freeStorageBytes free space on `/data`, null when unknown.
 * @property currentLauncher the package of the app that answers the Home key, null when unknown.
 * @property device the codename, `ro.product.device` (matched by the model lists).
 */
public data class DeviceProfile(
    val serial: String,
    val manufacturer: String,
    val model: String,
    val androidVersion: String,
    val sdkLevel: Int,
    val family: DeviceFamily,
    val fireOsVersion: String?,
    val freeStorageBytes: Long?,
    val currentLauncher: String?,
    val suspicions: Set<SuspicionSignal>,
    val device: String = "",
) {
    /** Android 11 (API 30) and later support wireless debugging with pairing. */
    val supportsWirelessPairing: Boolean get() = sdkLevel >= 30

    /** Android private DNS exists from Android 9 (API 28); on Fire OS only on [measured models][FIRE_TV_PRIVATE_DNS_MODELS]. */
    val supportsPrivateDns: Boolean
        get() = sdkLevel >= 28 &&
            (family != DeviceFamily.FIRE_OS || FIRE_TV_PRIVATE_DNS_MODELS.any { it.equals(model, ignoreCase = true) })

    /** A Fire TV where the private DNS is offered: an Amazon update may reset it, the user is told so. */
    val privateDnsMayBeResetByUpdates: Boolean get() = supportsPrivateDns && family == DeviceFamily.FIRE_OS

    /** Package of the app that currently answers the Home key, if known. */
    val currentLauncherPackage: String? get() = currentLauncher?.substringBefore('/')

    /** "Manufacturer Model", or the model alone. */
    val displayName: String get() = if (manufacturer.isBlank()) model else "$manufacturer $model"

    public companion object {
        /**
         * Fire TV models whose private DNS was measured with the device check (applied, used, kept after a restart,
         * undone): Fire TV Stick 4K Max 2nd generation on Fire OS 8 (2026-11-27). Other Fire TV models stay off until
         * they pass the same check. Compared without case.
         */
        public val FIRE_TV_PRIVATE_DNS_MODELS: Set<String> = setOf("AFTKRT")
    }
}
