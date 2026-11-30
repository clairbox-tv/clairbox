using Clairbox.Core.Adb;
using Clairbox.Core.Processes;

namespace Clairbox.Core.Tests.Fakes;

/// <summary>A box with state: installed and disabled packages, settings. Answers like Android does.</summary>
internal sealed class FakeBox : IAdbClient
{
    public HashSet<string> Installed { get; } = new(StringComparer.Ordinal);

    public HashSet<string> Disabled { get; } = new(StringComparer.Ordinal);

    public Dictionary<string, string> Settings { get; } = new(StringComparer.Ordinal);

    public Dictionary<string, string> ApkPackages { get; } = new(StringComparer.Ordinal);

    public List<string> Commands { get; } = [];

    public string? FailOn { get; set; }

    public List<string> HomeApps { get; } = ["com.google.android.tvlauncher"];

    public List<string> SettingsApps { get; } = ["com.android.tv.settings"];

    public List<string> InputApps { get; } = [];

    public HashSet<string> TvInputDrivers { get; } = new(StringComparer.Ordinal);

    public bool Internet { get; set; } = true;

    /// <summary>Apps with a phone launcher entry only (no LEANBACK_LAUNCHER activity).</summary>
    public HashSet<string> NoLeanbackLauncher { get; } = new(StringComparer.Ordinal);

    /// <summary>getprop values; empty means the box tells nothing.</summary>
    public Dictionary<string, string> Props { get; } = new(StringComparer.Ordinal);

    public List<string> Features { get; } = [];

    /// <summary>Whether the box really resolves through its private DNS once set (false: Fire TV style).</summary>
    public bool HonorsPrivateDns { get; set; } = true;

    /// <summary>Names the private DNS blocks (answer 0.0.0.0).</summary>
    public HashSet<string> BlockedByDns { get; } = new(StringComparer.Ordinal) { "doubleclick.net", "googleadservices.com", "malware.testcategory.com" };

    /// <summary>Names the home network already blocks, whatever the box's DNS (a router ad filter).</summary>
    public HashSet<string> BlockedByNetwork { get; } = new(StringComparer.Ordinal);

    /// <summary>Disables that do not survive a restart (an OEM that re-enables its apps at boot).</summary>
    public HashSet<string> ReenabledAtBoot { get; } = new(StringComparer.Ordinal);

    public int Reboots { get; private set; }

    /// <summary>The network drops ping replies (emulators, some routers): names still resolve.</summary>
    public bool DropsPing { get; set; }

    /// <summary>No store app answers market:// links (emulator images without Google Play).</summary>
    public bool NoStoreApp { get; set; }

    public void Reboot()
    {
        Reboots++;
        Disabled.ExceptWith(ReenabledAtBoot);
    }

    /// <summary>Internet comes back only after this many failed checks (a private DNS that validates late).</summary>
    public int InternetFailuresFirst { get; set; }

    public Task<bool> StartServerAsync(CancellationToken cancellationToken = default) => Task.FromResult(true);

    public Task<AdbCommandOutcome> ConnectAsync(AdbEndpoint endpoint, CancellationToken cancellationToken = default) =>
        Task.FromResult(new AdbCommandOutcome(true, string.Empty));

    public Task<AdbCommandOutcome> PairAsync(AdbEndpoint endpoint, string pairingCode, CancellationToken cancellationToken = default) =>
        Task.FromResult(new AdbCommandOutcome(true, string.Empty));

    public Task DisconnectAsync(string serial, CancellationToken cancellationToken = default) => Task.CompletedTask;

    public Task<IReadOnlyList<AdbDevice>> ListDevicesAsync(CancellationToken cancellationToken = default) =>
        Task.FromResult<IReadOnlyList<AdbDevice>>([]);

    public Task<IReadOnlyList<MdnsService>> ListMdnsServicesAsync(CancellationToken cancellationToken = default) =>
        Task.FromResult<IReadOnlyList<MdnsService>>([]);

    public Task<ProcessResult> InstallAsync(string serial, string apkPath, CancellationToken cancellationToken = default)
    {
        Commands.Add($"install {Path.GetFileName(apkPath)}");
        if (ApkPackages.TryGetValue(apkPath, out var package))
        {
            Installed.Add(package);
            return Ok("Success");
        }

        return Task.FromResult(new ProcessResult(1, string.Empty, "Failure [INSTALL_FAILED_INVALID_APK]", false));
    }

    public Task<ProcessResult> SwitchToUsbAsync(string serial, CancellationToken cancellationToken = default) => Ok(string.Empty);

    public Task<ProcessResult> ShellAsync(string serial, IReadOnlyList<ShellToken> command, CancellationToken cancellationToken = default)
    {
        var w = command.Select(t => t.Value).ToArray();
        var text = string.Join(' ', w);
        Commands.Add(text);
        if (FailOn is not null && text.StartsWith(FailOn, StringComparison.Ordinal))
        {
            return Task.FromResult(new ProcessResult(1, string.Empty, "Error: refused", false));
        }

        switch (w)
        {
            case ["getprop"]:
                return Ok(string.Join('\n', Props.Select(prop => $"[{prop.Key}]: [{prop.Value}]")));
            case ["pm", "list", "features"]:
                return Ok(string.Join('\n', Features.Select(feature => "feature:" + feature)));
            case ["pm", "list", "packages"]:
                return Ok(string.Join('\n', Installed.Select(p => "package:" + p)));
            case ["pm", "list", "packages", "-d"]:
                return Ok(string.Join('\n', Disabled.Select(p => "package:" + p)));
            case ["cmd", "package", "resolve-activity", ..]:
                return Ok(HomeApps.Count == 0 ? "No activity found" : $"priority=0 preferredOrder=0 match=0x108000\n{HomeApps[0]}/.Main");
            case ["ping", "-c", "1", "-W", "3", var host]:
                var filtered = HonorsPrivateDns && Settings.TryGetValue("global/private_dns_mode", out var mode) && mode == "hostname";
                return Ok((filtered && BlockedByDns.Contains(host)) || BlockedByNetwork.Contains(host)
                    ? $"PING {host} (0.0.0.0) 56(84) bytes of data.\n64 bytes from 0.0.0.0: icmp_seq=1"
                    : $"PING {host} (142.250.1.1) 56(84) bytes of data.\n64 bytes from 142.250.1.1: icmp_seq=1");
            case ["pm", "path", var p]:
                return Ok(Installed.Contains(p) ? $"package:/data/app/{p}/base.apk" : string.Empty);
            case ["pm", "list", "packages", "-d", var p]:
                return Ok(Disabled.Contains(p) ? $"package:{p}" : string.Empty);
            case ["pm", "disable-user", "--user", "0", var p]:
                Disabled.Add(p);
                return Ok($"Package {p} new state: disabled-user");
            case ["pm", "enable", var p]:
                Disabled.Remove(p);
                return Ok($"Package {p} new state: enabled");
            case ["pm", "uninstall", var p]:
                return Ok(Installed.Remove(p) ? "Success" : "Failure [DELETE_FAILED_INTERNAL_ERROR]");
            case ["settings", "get", var ns, var key]:
                return Ok(Settings.TryGetValue($"{ns}/{key}", out var v) ? v : "null");
            case ["settings", "put", var ns, var key, var value]:
                Settings[$"{ns}/{key}"] = value;
                return Ok(string.Empty);
            case ["settings", "delete", var ns, var key]:
                Settings.Remove($"{ns}/{key}");
                return Ok("Deleted 1 rows");
            case ["cmd", "package", "query-activities", "--brief", "-a", "android.intent.action.MAIN", ..]:
                return Ok(Handlers(HomeApps));
            case ["cmd", "package", "query-activities", "--brief", "-a", "android.intent.action.VIEW", ..]:
                return Ok(Handlers(InputApps));
            case ["cmd", "package", "query-activities", "--brief", "-a", "android.settings.SETTINGS"]:
                return Ok(Handlers(SettingsApps));
            case ["dumpsys", "package", var p]:
                return Ok(Installed.Contains(p)
                    ? $"Packages:\n  Package [{p}] (1a2b3c):\n    requested permissions:\n      android.permission.INTERNET\n"
                      + (TvInputDrivers.Contains(p) ? "      android.permission.TV_INPUT_HARDWARE\n" : string.Empty)
                    : "Unable to find package: " + p);
            case ["ping", ..]:
                if (InternetFailuresFirst > 0)
                {
                    InternetFailuresFirst--;
                    return Ok("ping: unknown host connectivitycheck.gstatic.com");
                }

                if (Internet && DropsPing)
                {
                    return Ok("PING connectivitycheck.gstatic.com (142.250.1.94) 56(84) bytes of data.\n\n--- ping statistics ---\n1 packets transmitted, 0 received, 100% packet loss");
                }

                return Ok(Internet ? "64 bytes from 142.250.1.1: icmp_seq=1 ttl=117 time=8 ms" : "ping: unknown host connectivitycheck.gstatic.com");
            case ["monkey", "-p", var p, "-c", var category, "1"]:
                var launchable = Installed.Contains(p)
                    && (category != "android.intent.category.LEANBACK_LAUNCHER" || !NoLeanbackLauncher.Contains(p));
                return Ok(launchable
                    ? ":Monkey: seed=1 count=1\nEvents injected: 1"
                    : "** No activities found to run, monkey aborted.");
            case ["am", "start", ..]:
                return Ok(NoStoreApp
                    ? "Starting: Intent { act=android.intent.action.VIEW }\nError: Activity not started, unable to resolve Intent { act=android.intent.action.VIEW }"
                    : "Starting: Intent { act=android.intent.action.VIEW }");
            default:
                return Ok(string.Empty);
        }
    }

    private static string Handlers(List<string> apps) =>
        apps.Count == 0 ? "No activities found" : string.Join('\n', apps.Select(app => $"priority=0 preferredOrder=0 match=0x108000 specificIndex=-1 isDefault=true\n{app}/.Main"));

    private static Task<ProcessResult> Ok(string output) => Task.FromResult(new ProcessResult(0, output, string.Empty, false));
}
