namespace Clairbox.Core.Devices;

/// <summary>The family of operating system on the box.</summary>
public enum DeviceFamily
{
    /// <summary>Google TV (Android TV with the Google TV home screen).</summary>
    GoogleTv,

    /// <summary>Android TV (leanback) without Google TV.</summary>
    AndroidTv,

    /// <summary>Amazon Fire TV running Fire OS (Android based).</summary>
    FireOs,

    /// <summary>Android, but not a TV device (phone, tablet, generic AOSP box).</summary>
    OtherAndroid,
}

/// <summary>Weak signals that the box may have been tampered with. Shown with care, never as a verdict.</summary>
public enum SuspicionSignal
{
    /// <summary>Build signed with public test keys (<c>ro.build.tags=test-keys</c>).</summary>
    TestKeys,

    /// <summary>ADB does not require authorization (<c>ro.adb.secure=0</c>).</summary>
    AdbWithoutAuthorization,

    /// <summary>Not an Amazon device, yet no Google Play Store: often an uncertified box.</summary>
    NoPlayStore,

    /// <summary>Network ADB was already open before Clairbox touched the box.</summary>
    AdbAlreadyOpen,
}

/// <summary>What Clairbox knows about a connected box.</summary>
public sealed record DeviceProfile(
    string Serial,
    string Manufacturer,
    string Model,
    string AndroidVersion,
    int SdkLevel,
    DeviceFamily Family,
    string? FireOsVersion,
    long? FreeStorageBytes,
    string? CurrentLauncher,
    IReadOnlySet<SuspicionSignal> Suspicions,
    string Device = "")
{
    /// <summary>Android 11 (API 30) and later support wireless debugging with pairing.</summary>
    public bool SupportsWirelessPairing => SdkLevel >= 30;

    /// <summary>
    /// Fire TV models whose private DNS was measured with the device check (applied, used, kept after a restart,
    /// undone): Fire TV Stick 4K Max 2nd generation on Fire OS 8 (2026-11-27). Other Fire TV models stay off until
    /// they pass the same check.
    /// </summary>
    public static readonly IReadOnlySet<string> FireTvPrivateDnsModels = new HashSet<string>(StringComparer.OrdinalIgnoreCase) { "AFTKRT" };

    /// <summary>Android private DNS exists from Android 9 (API 28); on Fire OS only on measured models.</summary>
    public bool SupportsPrivateDns => SdkLevel >= 28 && (Family != DeviceFamily.FireOs || FireTvPrivateDnsModels.Contains(Model));

    /// <summary>A Fire TV where the private DNS is offered: an Amazon update may reset it, the user is told so.</summary>
    public bool PrivateDnsMayBeResetByUpdates => SupportsPrivateDns && Family == DeviceFamily.FireOs;

    /// <summary>Package of the app that currently answers the Home key, if known.</summary>
    public string? CurrentLauncherPackage => CurrentLauncher?.Split('/')[0];

    public string DisplayName => string.IsNullOrWhiteSpace(Manufacturer) ? Model : $"{Manufacturer} {Model}";
}
