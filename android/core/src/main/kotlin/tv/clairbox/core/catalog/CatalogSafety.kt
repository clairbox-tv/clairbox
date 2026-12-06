package tv.clairbox.core.catalog

/**
 * Hard limits that no catalog can lift (port of the desktop app's `Safety`). The validator refuses a catalog that
 * crosses them; a recipe engine checks them again before sending anything to the box.
 */
public object CatalogSafety {
    /**
     * Packages that are never disabled: system core, Google Play and its services, setup and cast (setupwraith), and
     * the original home screens (a new home is added next to them, never by disabling them).
     */
    public val PROTECTED_PACKAGES: Set<String> = setOf(
        "android",
        "com.android.systemui",
        "com.android.settings",
        "com.android.tv.settings",
        "com.android.vending",
        "com.android.packageinstaller",
        "com.android.shell",
        "com.android.inputmethod.latin",
        "com.google.android.gms",
        "com.google.android.gsf",
        "com.google.android.packageinstaller",
        "com.google.android.tungsten.setupwraith",
        "com.google.android.apps.tv.launcherx",
        "com.google.android.tvlauncher",
        "com.google.android.leanbacklauncher",
        "com.amazon.tv.launcher",
        "com.amazon.tv.settings.v2",
        "com.amazon.venezia",
        "com.mitv.tvhome",
        "com.android.location.fused",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.android.modulemetadata",
        "com.google.android.modulemetadata",
        "com.android.sdksandbox",
        "com.google.android.sdksandbox",
        "com.cltv.mal",
        "com.mediatek.tis",
        "com.mediatek.tv.service",
        "com.mediatek.tv.agent",
    )

    /**
     * Package name prefixes that are never disabled. Core list ported from CleanYourTV's disable.sh (MIT): without
     * these, Android itself or the TV middleware can stop booting.
     */
    public val PROTECTED_PREFIXES: List<String> = listOf(
        "android.ext.services",
        "android.ext.shared",
        "com.android.ext.services",
        "com.android.ext.shared",
        "com.google.android.ext.services",
        "com.google.android.ext.shared",
        "com.google.android.overlay.modules",
        "com.android.providers.",
        "com.android.server.",
        "com.android.networkstack",
        "com.android.bluetooth",
        "com.android.phone",
    )

    /** Content providers that tested lists turn off and that no TV feature uses (exceptions to the prefixes). */
    private val ALLOWED_PROVIDERS: Set<String> = setOf(
        "com.android.providers.calendar",
        "com.android.providers.contacts",
        "com.android.providers.userdictionary",
        "com.android.providers.blockednumber",
    )

    /** The only settings a recipe may change, as `namespace/key`. */
    public val ALLOWED_SETTINGS: Set<String> = setOf(
        "global/private_dns_mode",
        "global/private_dns_specifier",
    )

    /** Setting keys that turn on accessibility services (never allowed, and never in the Play edition). */
    public val ACCESSIBILITY_SETTING_KEYS: Set<String> = setOf(
        "enabled_accessibility_services",
        "accessibility_enabled",
    )

    /**
     * Apps and services people use, which a model list may turn off by its owner's choice: streaming apps, voice,
     * casting, the phone remote, the screen reader, keyboards. A model list in the catalog never disables them.
     */
    public val KEPT_BY_DEFAULT_PREFIXES: List<String> = listOf(
        "com.netflix.",
        "com.amazon.amazonvideo.",
        "com.amazon.avod",
        "com.google.android.youtube",
        "com.google.android.katniss",
        "com.google.android.speech.pumpkin",
        "com.google.android.googlequicksearchbox",
        "com.google.android.tv.remote.service",
        "com.google.android.apps.mediashell",
        "com.google.android.marvin.talkback",
        "com.google.android.tts",
        "com.google.android.inputmethod",
        "com.google.android.leanback.ime",
        "com.amazon.tv.ime",
        "com.amazon.vizzini",
        "com.amazon.alexa",
        "com.disney.",
        "com.spotify.",
        "com.hbo",
        "com.wbd.",
        "com.plexapp.",
        "tv.twitch.",
        "com.canal.",
        "fr.francetv.",
        "com.molotov.",
    )

    private val KEPT_BY_DEFAULT_EXACT: Set<String> = setOf(
        "com.google.android.tv",
        "com.google.android.videos",
    )

    /** True for packages that must never be disabled. */
    public fun isProtected(packageName: String): Boolean =
        packageName in PROTECTED_PACKAGES ||
            (PROTECTED_PREFIXES.any { packageName.startsWith(it) } && packageName !in ALLOWED_PROVIDERS)

    /** True for apps people use, which no model list in the catalog may turn off. */
    public fun isKeptByDefault(packageName: String): Boolean =
        packageName in KEPT_BY_DEFAULT_EXACT || KEPT_BY_DEFAULT_PREFIXES.any { packageName.startsWith(it) }

    /** True when a recipe may change this setting. */
    public fun isAllowedSetting(namespace: String, key: String): Boolean = "$namespace/$key" in ALLOWED_SETTINGS
}
