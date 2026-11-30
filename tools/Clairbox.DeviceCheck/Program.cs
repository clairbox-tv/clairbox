using System.Globalization;
using Clairbox.Core.Adb;
using Clairbox.Core.Apks;
using Clairbox.Core.Catalog;
using Clairbox.Core.Diagnostics;
using Clairbox.Core.Processes;
using Clairbox.Core.Recipes;
using Clairbox.Core.Setup;

// Lot 5 device test. See docs/DEVICE_TESTS.md.
//   clairbox-devicecheck profile --box 192.168.1.85
//   clairbox-devicecheck check --serial emulator-5554 --pack fewer-ads --dns dns-adguard --reboot
//   clairbox-devicecheck check --box 192.168.1.40 --dns dns-adguard --force-dns --reboot
//   clairbox-devicecheck check --serial emulator-5554 --dns-host dns.quad9.net
//   clairbox-devicecheck undo --box 192.168.1.85
//   clairbox-devicecheck fetch novafast
if (args is ["fetch", var appId])
{
    return await Fetch.RunAsync(appId);
}

var options = Arguments.Parse(args);
if (options is null)
{
    Console.Error.WriteLine("""
        usage: clairbox-devicecheck <profile|check|undo> (--box <ip[:port]> | --serial <serial>) [options]
               clairbox-devicecheck fetch <app id>   download and verify a catalog APK, without a box
          --adb <path>          adb to use (default: adb from PATH)
          --catalog <path>      catalog.json (default: catalog/catalog.json above the current folder)
          --pack <id>           a pack, as in the wizard (fewer-ads, essential)
          --recipes <a,b>       recipes picked by hand instead of a pack
          --home <id>           a home screen recipe (home-projectivy)
          --player <id>         a player app (vlc, kodi...)
          --dns <id>            a private DNS recipe (dns-adguard, dns-cloudflare-security)
          --dns-host <name>     a custom private DNS: the provider's DNS-over-TLS host name (dns.quad9.net)
          --profile <file>      a help profile (.clairbox) instead of the options above
          --force-dns           also try the DNS where Clairbox does not offer it (Fire TV): to measure
          --reboot              restart the box after the changes and check again
          --keep                leave the changes on the box (put them back later with `undo`)
          --report <file.md>    where to write the report (default: devicecheck-<model>-<time>.md)
        """);
    return 2;
}

var adb = new AdbClient(options.Adb, new ProcessRunner());
if (!await adb.StartServerAsync())
{
    Console.Error.WriteLine($"Cannot start adb ({options.Adb}).");
    return 1;
}

var serial = options.Serial;
AdbEndpoint? endpoint = null;
if (options.Box is not null)
{
    if (!AdbEndpoint.TryParse(options.Box, out endpoint) || endpoint is null)
    {
        Console.Error.WriteLine($"Not an address: {options.Box}");
        return 2;
    }

    var connected = await adb.ConnectAsync(endpoint);
    if (!connected.Succeeded)
    {
        Console.Error.WriteLine($"Cannot connect to {endpoint}: {connected.Output.Trim()} (allow this computer on the TV, then try again)");
        return 1;
    }

    serial = endpoint.ToString();
}

var catalog = Catalogs.Load(options.Catalog);
var dataDirectory = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Clairbox", "devicecheck");
using var http = new HttpClient { Timeout = TimeSpan.FromMinutes(5) };
var check = new DeviceCheck(
    adb,
    new FileJournalStore(Path.Combine(dataDirectory, "journal")),
    new HttpApkSource(http, Path.Combine(dataDirectory, "apk-cache")));

switch (options.Command)
{
    case "profile":
    {
        var profile = await new Clairbox.Core.Devices.DeviceProfiler(adb).ReadAsync(serial!, false);
        Console.WriteLine($"{profile.DisplayName} ({profile.Device}), {profile.Family}, Android {profile.AndroidVersion} (API {profile.SdkLevel}), Fire OS {profile.FireOsVersion ?? "-"}");
        Console.WriteLine($"Home: {profile.CurrentLauncher ?? "unknown"}; private DNS offered: {profile.SupportsPrivateDns}");
        var lists = SetupPlanner.MatchingLists(catalog, profile);
        Console.WriteLine($"Model lists: {(lists.Count == 0 ? "none" : string.Join(", ", lists.Select(list => $"{list.Id} ({list.Steps.Count})")))}");
        return 0;
    }

    case "undo":
    {
        var undo = await check.UndoAsync(serial!);
        Console.WriteLine($"{undo.Undone} changes put back.");
        foreach (var failure in undo.Failures)
        {
            Console.Error.WriteLine("Not put back: " + failure);
        }

        return undo.Succeeded ? 0 : 1;
    }

    default:
    {
        if (options.DnsHost is not null)
        {
            if (options.Dns is not null || options.ProfileFile is not null)
            {
                Console.Error.WriteLine("--dns-host cannot be combined with --dns or --profile.");
                return 2;
            }

            if (!PrivateDnsHost.TryParse(options.DnsHost, out _, out var hostError))
            {
                Console.Error.WriteLine($"Not a DNS-over-TLS host name ({hostError}): type the provider's host name, for example dns.quad9.net, not an address or a URL.");
                return 2;
            }
        }

        var choices = options.ProfileFile is null
            ? new SetupSelection(options.Pack, options.Recipes, options.Home, options.Player, options.DnsHost is null ? options.Dns : CustomPrivateDns.RecipeId, options.DnsHost).ToChoices(catalog)
            : HelpProfiles.Read(File.ReadAllBytes(options.ProfileFile), catalog).ToChoices(catalog);
        var progress = new Progress<CheckLine>(line => Console.WriteLine($"{(line.Ok ? "  ok  " : "  FAIL")} {line.Text}"));
        var report = await check.RunAsync(
            serial!,
            catalog,
            new DeviceCheckOptions(choices, options.ForceDns, options.Reboot, options.Keep),
            ct => Restart.RunAsync(adb, serial!, endpoint, ct),
            progress);
        var now = DateTimeOffset.UtcNow;
        var path = options.Report ?? string.Create(
            CultureInfo.InvariantCulture,
            $"devicecheck-{Safe(report.Profile.Model)}-{now:yyyyMMdd-HHmm}.md");
        File.WriteAllText(path, report.ToMarkdown(now));
        Console.WriteLine($"{(report.Passed ? "PASS" : "FAIL")}, report: {Path.GetFullPath(path)}");
        return report.Passed ? 0 : 1;
    }
}

static string Safe(string text) =>
    new(text.Select(c => char.IsAsciiLetterOrDigit(c) ? c : '_').DefaultIfEmpty('x').ToArray());

internal sealed record Arguments(
    string Command,
    string Adb,
    string? Box,
    string? Serial,
    string? Catalog,
    string? Pack,
    IReadOnlyList<string>? Recipes,
    string? Home,
    string? Player,
    string? Dns,
    string? DnsHost,
    string? ProfileFile,
    bool ForceDns,
    bool Reboot,
    bool Keep,
    string? Report)
{
    private static readonly char[] Comma = [','];

    public static Arguments? Parse(string[] args)
    {
        if (args.Length == 0 || args[0] is not ("profile" or "check" or "undo"))
        {
            return null;
        }

        var values = new Dictionary<string, string>(StringComparer.Ordinal);
        var flags = new HashSet<string>(StringComparer.Ordinal);
        for (var i = 1; i < args.Length; i++)
        {
            switch (args[i])
            {
                case "--force-dns" or "--reboot" or "--keep":
                    flags.Add(args[i]);
                    break;
                case var name when name.StartsWith("--", StringComparison.Ordinal) && i + 1 < args.Length:
                    values[name] = args[++i];
                    break;
                default:
                    return null;
            }
        }

        string? Value(string name) => values.TryGetValue(name, out var value) ? value : null;
        var parsed = new Arguments(
            args[0],
            Value("--adb") ?? Environment.GetEnvironmentVariable("ADB") ?? "adb",
            Value("--box"),
            Value("--serial"),
            Value("--catalog"),
            Value("--pack"),
            Value("--recipes")?.Split(Comma, StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries),
            Value("--home"),
            Value("--player"),
            Value("--dns"),
            Value("--dns-host"),
            Value("--profile"),
            flags.Contains("--force-dns"),
            flags.Contains("--reboot"),
            flags.Contains("--keep"),
            Value("--report"));
        return (parsed.Box is null) == (parsed.Serial is null) ? null : parsed;
    }
}

internal static class Catalogs
{
    public static CatalogDocument Load(string? path)
    {
        path ??= Find();
        // A maintainer tool: the catalog from the working tree, signature not required.
        return CatalogLoader.Load(File.ReadAllBytes(path), null, null, true, 0, DateTimeOffset.UtcNow).Document;
    }

    private static string Find()
    {
        for (var dir = new DirectoryInfo(Environment.CurrentDirectory); dir is not null; dir = dir.Parent)
        {
            var candidate = Path.Combine(dir.FullName, "catalog", "catalog.json");
            if (File.Exists(candidate))
            {
                return candidate;
            }
        }

        throw new FileNotFoundException("catalog/catalog.json not found: pass --catalog.");
    }
}

internal static class Restart
{
    /// <summary>Restarts the box, waits until it has booted and its network is up again.</summary>
    public static async Task<bool> RunAsync(IAdbClient adb, string serial, AdbEndpoint? endpoint, CancellationToken ct)
    {
        Console.WriteLine("  ...  restarting the box");
        await adb.ShellAsync(serial, ["reboot"], ct);
        await Task.Delay(TimeSpan.FromSeconds(20), ct);
        var deadline = DateTimeOffset.UtcNow.AddMinutes(4);
        while (DateTimeOffset.UtcNow < deadline)
        {
            if (endpoint is not null)
            {
                await adb.ConnectAsync(endpoint, ct);
            }

            var booted = await adb.ShellAsync(serial, ["getprop", "sys.boot_completed"], ct);
            if (booted.StandardOutput.Trim() == "1")
            {
                // Let Wi-Fi and the private DNS validation settle, as a user would.
                await Task.Delay(TimeSpan.FromSeconds(30), ct);
                return true;
            }

            await Task.Delay(TimeSpan.FromSeconds(5), ct);
        }

        return false;
    }
}

internal static class Fetch
{
    /// <summary>Downloads a catalog APK and checks its size and SHA-256, as the app does before installing it.</summary>
    public static async Task<int> RunAsync(string appId)
    {
        var catalog = Catalogs.Load(null);
        if (catalog.FindApp(appId) is not { } app || app.Install.Method != InstallMethods.Apk)
        {
            Console.Error.WriteLine($"{appId} is not an APK of the catalog.");
            return 2;
        }

        var cache = Path.Combine(Path.GetTempPath(), "clairbox-devicecheck-fetch");
        using var http = new HttpClient { Timeout = TimeSpan.FromMinutes(5) };
        try
        {
            var path = await new HttpApkSource(http, cache).FetchAsync(app);
            Console.WriteLine($"PASS {app.Name}: {new FileInfo(path).Length} bytes, SHA-256 {app.Install.Sha256} verified, from {app.Install.Url}");
            return 0;
        }
        catch (Exception ex) when (ex is ApkVerificationException or HttpRequestException or IOException or TaskCanceledException)
        {
            Console.Error.WriteLine($"FAIL {app.Name}: {ex.GetType().Name}: {ex.Message}");
            return 1;
        }
    }
}
