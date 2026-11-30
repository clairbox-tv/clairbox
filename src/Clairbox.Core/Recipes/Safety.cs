namespace Clairbox.Core.Recipes;

/// <summary>Hard limits that no catalog can lift.</summary>
public static class Safety
{
    /// <summary>
    /// Packages that are never disabled: system core, Google Play and its services, setup and cast (setupwraith),
    /// and the original home screens (replacing the home screen goes through the accessibility method instead).
    /// </summary>
    public static readonly IReadOnlySet<string> ProtectedPackages = new HashSet<string>(StringComparer.Ordinal)
    {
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
    };

    /// <summary>
    /// Package name prefixes that are never disabled. Core list ported from CleanYourTV's disable.sh (MIT): without
    /// these, Android itself or the TV middleware can stop booting.
    /// </summary>
    public static readonly IReadOnlyList<string> ProtectedPrefixes =
    [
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
    ];

    /// <summary>The only settings a recipe may change, as "namespace/key".</summary>
    public static readonly IReadOnlySet<string> AllowedSettings = new HashSet<string>(StringComparer.Ordinal)
    {
        "global/private_dns_mode",
        "global/private_dns_specifier",
    };

    /// <summary>Content providers that tested lists turn off and that no TV feature uses.</summary>
    private static readonly HashSet<string> AllowedProviders = new HashSet<string>(StringComparer.Ordinal)
    {
        "com.android.providers.calendar",
        "com.android.providers.contacts",
        "com.android.providers.userdictionary",
        "com.android.providers.blockednumber",
    };

    /// <summary>
    /// Apps and services people use, which a model list may turn off by its owner's choice: streaming apps, voice,
    /// casting, the phone remote, the screen reader, keyboards. Clairbox's "fewer ads" pack never disables them.
    /// </summary>
    public static readonly IReadOnlyList<string> KeptByDefaultPrefixes =
    [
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
    ];

    private static readonly HashSet<string> KeptByDefaultExact = new HashSet<string>(StringComparer.Ordinal)
    {
        "com.google.android.tv",
        "com.google.android.videos",
    };

    public static bool IsProtected(string package) =>
        ProtectedPackages.Contains(package)
        || (ProtectedPrefixes.Any(prefix => package.StartsWith(prefix, StringComparison.Ordinal))
            && !AllowedProviders.Contains(package));

    /// <summary>True for apps people use, kept by the "fewer ads" pack even when a model list turns them off.</summary>
    public static bool IsKeptByDefault(string package) =>
        KeptByDefaultExact.Contains(package)
        || KeptByDefaultPrefixes.Any(prefix => package.StartsWith(prefix, StringComparison.Ordinal));

    public static bool IsAllowedSetting(string ns, string key) => AllowedSettings.Contains($"{ns}/{key}");
}
