using Clairbox.Core.Adb;

namespace Clairbox.Core.Diagnostics;

/// <summary>A setting compared before and after a test run.</summary>
public sealed record WatchedSetting(string Namespace, string Key)
{
    public override string ToString() => $"{Namespace}/{Key}";
}

/// <summary>
/// The state of a box that a run may change: installed and disabled apps, and some settings. Taken before a test and
/// after "Undo everything", the two must be equal.
/// </summary>
public sealed record BoxSnapshot(
    IReadOnlySet<string> Installed,
    IReadOnlySet<string> Disabled,
    IReadOnlyDictionary<WatchedSetting, string?> Settings)
{
    public static readonly IReadOnlyList<WatchedSetting> DefaultSettings =
    [
        new("global", "private_dns_mode"),
        new("global", "private_dns_specifier"),
    ];

    public static async Task<BoxSnapshot> TakeAsync(
        IAdbClient adb,
        string serial,
        IEnumerable<WatchedSetting> settings,
        CancellationToken cancellationToken = default)
    {
        var installed = await adb.ShellAsync(serial, ["pm", "list", "packages"], cancellationToken).ConfigureAwait(false);
        var disabled = await adb.ShellAsync(serial, ["pm", "list", "packages", "-d"], cancellationToken).ConfigureAwait(false);
        var values = new Dictionary<WatchedSetting, string?>();
        foreach (var setting in settings.Distinct())
        {
            values[setting] = await ReadSettingAsync(adb, serial, setting, cancellationToken).ConfigureAwait(false);
        }

        return new BoxSnapshot(
            AdbOutputParser.ParsePackages(installed.StandardOutput),
            AdbOutputParser.ParsePackages(disabled.StandardOutput),
            values);
    }

    public static async Task<string?> ReadSettingAsync(IAdbClient adb, string serial, WatchedSetting setting, CancellationToken cancellationToken = default)
    {
        var result = await adb.ShellAsync(serial, ["settings", "get", setting.Namespace, setting.Key], cancellationToken).ConfigureAwait(false);
        var value = result.StandardOutput.Trim();
        return !result.Succeeded || value.Length == 0 || value == "null" ? null : value;
    }

    /// <summary>What differs from <paramref name="before"/>, one readable line each; empty when nothing does.</summary>
    public IReadOnlyList<string> DifferencesFrom(BoxSnapshot before)
    {
        var lines = new List<string>();
        lines.AddRange(Installed.Except(before.Installed).Order(StringComparer.Ordinal).Select(p => $"installed: {p}"));
        lines.AddRange(before.Installed.Except(Installed).Order(StringComparer.Ordinal).Select(p => $"removed: {p}"));
        lines.AddRange(Disabled.Except(before.Disabled).Order(StringComparer.Ordinal).Select(p => $"still disabled: {p}"));
        lines.AddRange(before.Disabled.Except(Disabled).Order(StringComparer.Ordinal).Select(p => $"enabled, was disabled: {p}"));
        foreach (var (setting, value) in before.Settings)
        {
            var now = Settings.TryGetValue(setting, out var current) ? current : null;
            if (now != value)
            {
                lines.Add($"{setting}: {value ?? "(unset)"} -> {now ?? "(unset)"}");
            }
        }

        return lines;
    }
}
