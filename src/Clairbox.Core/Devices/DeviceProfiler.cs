using System.Globalization;
using Clairbox.Core.Adb;

namespace Clairbox.Core.Devices;

/// <summary>Reads a box's properties over ADB and builds its <see cref="DeviceProfile"/>. Read-only.</summary>
public sealed partial class DeviceProfiler
{
    internal const string GoogleTvLauncher = "com.google.android.apps.tv.launcherx";
    internal const string PlayStore = "com.android.vending";
    internal const string LeanbackFeature = "android.software.leanback";

    private readonly IAdbClient _adb;

    public DeviceProfiler(IAdbClient adb) => _adb = adb;

    public async Task<DeviceProfile> ReadAsync(
        string serial,
        bool adbWasAlreadyOpen,
        CancellationToken cancellationToken = default)
    {
        var props = AdbOutputParser.ParseGetprop(
            (await _adb.ShellAsync(serial, ["getprop"], cancellationToken).ConfigureAwait(false)).StandardOutput);
        var packages = AdbOutputParser.ParsePackages(
            (await _adb.ShellAsync(serial, ["pm", "list", "packages"], cancellationToken).ConfigureAwait(false))
            .StandardOutput);
        var features = AdbOutputParser.ParseFeatures(
            (await _adb.ShellAsync(serial, ["pm", "list", "features"], cancellationToken).ConfigureAwait(false))
            .StandardOutput);
        var df = await _adb.ShellAsync(serial, ["df", "-k", "/data"], cancellationToken).ConfigureAwait(false);
        var home = await _adb.ShellAsync(
                serial,
                ["cmd", "package", "resolve-activity", "--brief", "-a", "android.intent.action.MAIN", "-c", "android.intent.category.HOME"],
                cancellationToken)
            .ConfigureAwait(false);

        return Build(serial, props, packages, features, df.StandardOutput, home.StandardOutput, adbWasAlreadyOpen);
    }

    /// <summary>
    /// The full Fire OS version: <c>ro.build.version.name</c> reads "Fire OS 8.1.8.5 (RS8185/3898)" while
    /// <c>ro.build.version.fireos</c> only holds the major version ("8.0") on Fire OS 8.
    /// </summary>
    internal static string? FireOsVersion(string versionName, string fireOsProp)
    {
        var match = FireOsName().Match(versionName);
        if (match.Success)
        {
            return match.Groups[1].Value;
        }

        return fireOsProp.Length > 0 ? fireOsProp : null;
    }

    [System.Text.RegularExpressions.GeneratedRegex(@"^Fire OS (\d+(?:\.\d+)+)")]
    private static partial System.Text.RegularExpressions.Regex FireOsName();

    /// <summary>Pure part of <see cref="ReadAsync"/>, unit tested with recorded device output.</summary>
    internal static DeviceProfile Build(
        string serial,
        IReadOnlyDictionary<string, string> props,
        IReadOnlySet<string> packages,
        IReadOnlySet<string> features,
        string dfOutput,
        string homeActivityOutput,
        bool adbWasAlreadyOpen)
    {
        string Prop(string key) => props.TryGetValue(key, out var value) ? value : string.Empty;

        var manufacturer = Prop("ro.product.manufacturer");
        var fireOs = Prop("ro.build.version.fireos");
        var isAmazon = manufacturer.Equals("Amazon", StringComparison.OrdinalIgnoreCase) || fireOs.Length > 0;
        var family = isAmazon
            ? DeviceFamily.FireOs
            : packages.Contains(GoogleTvLauncher)
                ? DeviceFamily.GoogleTv
                : features.Contains(LeanbackFeature)
                    ? DeviceFamily.AndroidTv
                    : DeviceFamily.OtherAndroid;

        var suspicions = new HashSet<SuspicionSignal>();
        if (Prop("ro.build.tags").Contains("test-keys", StringComparison.Ordinal))
        {
            suspicions.Add(SuspicionSignal.TestKeys);
        }

        if (Prop("ro.adb.secure") == "0")
        {
            suspicions.Add(SuspicionSignal.AdbWithoutAuthorization);
        }

        if (!isAmazon && !packages.Contains(PlayStore))
        {
            suspicions.Add(SuspicionSignal.NoPlayStore);
        }

        if (adbWasAlreadyOpen)
        {
            suspicions.Add(SuspicionSignal.AdbAlreadyOpen);
        }

        _ = int.TryParse(Prop("ro.build.version.sdk"), NumberStyles.None, CultureInfo.InvariantCulture, out var sdk);
        var freeKb = AdbOutputParser.ParseDfAvailableKilobytes(dfOutput);

        return new DeviceProfile(
            serial,
            manufacturer,
            Prop("ro.product.model"),
            Prop("ro.build.version.release"),
            sdk,
            family,
            isAmazon ? FireOsVersion(Prop("ro.build.version.name"), fireOs) : null,
            freeKb * 1024,
            ParseHomeComponent(homeActivityOutput),
            suspicions,
            Prop("ro.product.device"));
    }

    /// <summary>The last line of <c>resolve-activity --brief</c> is "package/activity".</summary>
    internal static string? ParseHomeComponent(string output)
    {
        var last = output.Replace("\r", string.Empty, StringComparison.Ordinal)
            .Split('\n', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries)
            .LastOrDefault();
        return last is not null && last.Contains('/', StringComparison.Ordinal) ? last.Split('/')[0] : null;
    }
}
