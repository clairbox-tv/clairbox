using System.Text;
using Clairbox.Core.Apks;
using Clairbox.Core.Catalog;
using Clairbox.Core.Diagnostics;
using Clairbox.Core.Recipes;
using Clairbox.Core.Setup;
using Clairbox.Core.Tests.Fakes;

namespace Clairbox.Core.Tests;

public sealed class Lot5Tests
{
    private const string Serial = "10.0.0.2:5555";
    private static readonly DateTimeOffset Now = new(2026, 11, 27, 20, 0, 0, TimeSpan.Zero);

    private readonly FakeBox _box = new();
    private readonly MemoryJournalStore _journal = new();

    private DeviceCheck Check => new(_box, _journal, new NoApks()) { InternetRetryDelay = TimeSpan.Zero };

    private static CatalogDocument Starter()
    {
        var dir = new DirectoryInfo(AppContext.BaseDirectory);
        while (!File.Exists(Path.Combine(dir!.FullName, "Clairbox.sln")))
        {
            dir = dir.Parent;
        }

        return CatalogLoader.Load(File.ReadAllBytes(Path.Combine(dir.FullName, "catalog", "catalog.json")), null, null, true, 0, Now).Document;
    }

    /// <summary>A Mi Box 3 as it answers adb: Android 9, leanback, Play Store, the stock launcher.</summary>
    private void MiBox3()
    {
        _box.Props["ro.product.manufacturer"] = "Xiaomi";
        _box.Props["ro.product.model"] = "MIBOX3";
        _box.Props["ro.product.device"] = "once";
        _box.Props["ro.build.version.release"] = "9";
        _box.Props["ro.build.version.sdk"] = "28";
        _box.Props["ro.build.tags"] = "release-keys";
        _box.Features.Add("android.software.leanback");
        _box.Installed.UnionWith(["com.android.vending", "com.google.android.tvlauncher", "com.android.tv.settings"]);
        foreach (var package in Starter().ModelRecipes.First(list => list.Match!.Matches("once", "MIBOX3"))
                     .Steps.OfType<DisablePackageStep>().Select(step => step.Package))
        {
            _box.Installed.Add(package);
        }
    }

    private void FireTv(string model = "AFTKA")
    {
        _box.Props["ro.product.manufacturer"] = "Amazon";
        _box.Props["ro.product.model"] = model;
        _box.Props["ro.product.device"] = "kara";
        _box.Props["ro.build.version.release"] = "11";
        _box.Props["ro.build.version.sdk"] = "30";
        _box.Props["ro.build.version.fireos"] = "8.1.0.3";
        _box.HomeApps[0] = "com.amazon.tv.launcher";
        _box.SettingsApps[0] = "com.amazon.tv.settings.v2";
        _box.Installed.UnionWith(["com.amazon.tv.launcher", "com.amazon.tv.settings.v2", "com.amazon.venezia"]);
    }

    private static SetupChoices FewerAds(string? dns = null) => new(["install-vlc", "install-xplore"], ModelList: true, DnsRecipe: dns);

    private Task<bool> Reboot(CancellationToken _)
    {
        _box.Reboot();
        return Task.FromResult(true);
    }

    [Fact]
    public async Task Full_run_on_a_mi_box_puts_everything_back()
    {
        MiBox3();
        var report = await Check.RunAsync(Serial, Starter(), new DeviceCheckOptions(FewerAds("dns-adguard"), Reboot: true), Reboot);

        Assert.True(report.Passed, report.ToMarkdown(Now));
        Assert.NotEmpty(report.Plan.ModelLists);
        Assert.Empty(_box.Disabled);
        Assert.False(_box.Settings.ContainsKey("global/private_dns_mode"));
        Assert.Equal(1, _box.Reboots);
        Assert.Contains(report.Lines, line => line.Text.Contains("uses the new DNS", StringComparison.Ordinal));
        Assert.Contains(report.Lines, line => line.Text.Contains("store page opened", StringComparison.Ordinal));
        Assert.Contains("PASS", report.ToMarkdown(Now), StringComparison.Ordinal);
    }

    [Fact]
    public async Task A_network_that_already_filters_ads_does_not_hide_the_dns()
    {
        MiBox3();
        _box.BlockedByNetwork.Add("doubleclick.net");
        var report = await Check.RunAsync(Serial, Starter(), new DeviceCheckOptions(new SetupChoices([], DnsRecipe: "dns-adguard"), Reboot: true), Reboot);

        Assert.True(report.Passed, report.ToMarkdown(Now));
        Assert.Contains(report.Lines, line => line.Text.StartsWith("DNS before: googleadservices.com", StringComparison.Ordinal));
        Assert.Equal(2, report.Lines.Count(line => line.Text.Contains("googleadservices.com", StringComparison.Ordinal) && line.Text.Contains("uses the new DNS", StringComparison.Ordinal)));
    }

    [Fact]
    public async Task Disables_lost_at_restart_are_reported()
    {
        MiBox3();
        var first = Starter().ModelRecipes.First(list => list.Match!.Matches("once", "MIBOX3")).Steps.OfType<DisablePackageStep>()
            .Select(step => step.Package)
            .First(package => !Safety.IsKeptByDefault(package) && !Safety.IsProtected(package));
        _box.ReenabledAtBoot.Add(first);

        var report = await Check.RunAsync(Serial, Starter(), new DeviceCheckOptions(FewerAds(), Reboot: true), Reboot);

        Assert.False(report.Passed);
        Assert.Contains(report.Lines, line => !line.Ok && line.Text.Contains(first, StringComparison.Ordinal));
    }

    [Fact]
    public async Task Measured_fire_tv_is_offered_the_dns()
    {
        FireTv("AFTKRT");
        var report = await Check.RunAsync(Serial, Starter(), new DeviceCheckOptions(new SetupChoices([], DnsRecipe: "dns-cloudflare-security"), Reboot: true), Reboot);

        Assert.True(report.Passed, report.ToMarkdown(Now));
        Assert.True(report.Profile.SupportsPrivateDns);
        Assert.True(report.Profile.PrivateDnsMayBeResetByUpdates);
        Assert.Contains(_box.Commands, command => command == "settings put global private_dns_mode hostname");
        Assert.False(_box.Settings.ContainsKey("global/private_dns_mode"));
    }

    [Fact]
    public async Task Fire_tv_dns_is_left_out_unless_forced()
    {
        FireTv();
        var report = await Check.RunAsync(Serial, Starter(), new DeviceCheckOptions(new SetupChoices([], DnsRecipe: "dns-adguard")));

        Assert.False(report.Passed);
        Assert.DoesNotContain(_box.Commands, command => command.StartsWith("settings put global private_dns", StringComparison.Ordinal));
    }

    [Fact]
    public async Task Forced_dns_on_fire_tv_tells_when_the_box_ignores_it()
    {
        FireTv();
        _box.HonorsPrivateDns = false;
        var report = await Check.RunAsync(Serial, Starter(), new DeviceCheckOptions(new SetupChoices([], DnsRecipe: "dns-adguard"), ForceDns: true));

        Assert.Contains(_box.Commands, command => command == "settings put global private_dns_mode hostname");
        Assert.Contains(report.Lines, line => !line.Ok && line.Text.Contains("does NOT use the new DNS", StringComparison.Ordinal));
        Assert.False(_box.Settings.ContainsKey("global/private_dns_mode"));
    }

    [Fact]
    public async Task Forced_dns_on_fire_tv_that_works_passes()
    {
        FireTv();
        var report = await Check.RunAsync(Serial, Starter(), new DeviceCheckOptions(new SetupChoices([], DnsRecipe: "dns-cloudflare-security"), ForceDns: true, Reboot: true), Reboot);

        Assert.True(report.Passed, report.ToMarkdown(Now));
        Assert.Contains(report.Lines, line => line.Text.Contains("malware.testcategory.com -> 0.0.0.0", StringComparison.Ordinal));
    }

    [Fact]
    public async Task Dns_without_internet_is_put_back()
    {
        MiBox3();
        _box.Internet = false;
        var report = await Check.RunAsync(Serial, Starter(), new DeviceCheckOptions(new SetupChoices([], DnsRecipe: "dns-adguard")));

        Assert.Contains(report.Lines, line => !line.Ok && line.Text.Contains("no Internet", StringComparison.Ordinal));
        Assert.False(_box.Settings.ContainsKey("global/private_dns_mode"));
        Assert.Contains(report.Lines, line => line.Ok && line.Text == "Box is back to its starting state");
    }

    [Fact]
    public async Task Keep_leaves_changes_and_undo_removes_them()
    {
        MiBox3();
        var report = await Check.RunAsync(Serial, Starter(), new DeviceCheckOptions(FewerAds(), Keep: true));
        Assert.True(report.Passed, report.ToMarkdown(Now));
        Assert.NotEmpty(_box.Disabled);

        var again = await Check.RunAsync(Serial, Starter(), new DeviceCheckOptions(FewerAds()));
        Assert.Contains(again.Lines, line => !line.Ok && line.Text.Contains("run `undo` first", StringComparison.Ordinal));

        var undo = await Check.UndoAsync(Serial);
        Assert.True(undo.Succeeded);
        Assert.Empty(_box.Disabled);
    }

    [Fact]
    public void Snapshot_differences_are_readable()
    {
        var setting = new WatchedSetting("global", "private_dns_mode");
        var before = new BoxSnapshot(new HashSet<string> { "a" }, new HashSet<string>(), new Dictionary<WatchedSetting, string?> { [setting] = null });
        var after = new BoxSnapshot(new HashSet<string> { "a", "b" }, new HashSet<string> { "a" }, new Dictionary<WatchedSetting, string?> { [setting] = "hostname" });

        Assert.Equal(["installed: b", "still disabled: a", "global/private_dns_mode: (unset) -> hostname"], after.DifferencesFrom(before));
        Assert.Empty(before.DifferencesFrom(before));
    }

    [Theory]
    [InlineData("PING doubleclick.net (0.0.0.0) 56(84) bytes of data.", DnsAnswer.Blocked)]
    [InlineData("PING doubleclick.net (142.250.75.238) 56(84) bytes of data.\n64 bytes from ...", DnsAnswer.Resolved)]
    [InlineData("ping: unknown host doubleclick.net", DnsAnswer.NotFound)]
    [InlineData("PING6 doubleclick.net (::) 56 data bytes", DnsAnswer.Blocked)]
    [InlineData("PING doubleclick.net (127.0.0.1) 56(84) bytes of data.\n64 bytes from localhost (127.0.0.1): icmp_seq=1", DnsAnswer.Blocked)]
    [InlineData("PING6 doubleclick.net (::1) 56 data bytes", DnsAnswer.Blocked)]
    [InlineData("", DnsAnswer.Unknown)]
    public void Ping_output_is_read(string output, DnsAnswer expected) =>
        Assert.Equal(expected, DnsProbe.Parse("doubleclick.net", output).Answer);

    [Fact]
    public void Shared_reports_keep_only_the_private_dns_fields()
    {
        const string line = "NetworkAgentInfo{ lp{{InterfaceName: wlan0 DnsAddresses: [ 192.168.1.254 ] UsePrivateDns: true PrivateDnsServerName: dns.adguard-dns.com ValidatedPrivateDnsAddresses: [94.140.15.15,94.140.14.14] Domains: home ServerAddress: /192.168.1.254 }} SignalStrength: -57 OwnerUid: 10204 }";

        var summary = DeviceCheck.SummarizePrivateDns(line);

        Assert.Equal("UsePrivateDns: true PrivateDnsServerName: dns.adguard-dns.com ValidatedPrivateDnsAddresses: [94.140.15.15,94.140.14.14]", summary);
        Assert.DoesNotContain("192.168", summary, StringComparison.Ordinal);
    }

    [Fact]
    public void Every_catalog_dns_has_a_test_name() =>
        Assert.All(Starter().DnsRecipes, dns =>
            Assert.NotEmpty(DnsProbe.TestDomains[dns.Steps.OfType<SetSettingStep>().First(step => step.Key == "private_dns_specifier").Value]));

    [Fact]
    public void Help_profile_round_trips()
    {
        var catalog = Starter();
        var selection = new SetupSelection("fewer-ads", Home: "home-projectivy", Player: "vlc", Dns: "dns-adguard");

        var read = HelpProfiles.Read(HelpProfiles.Write(selection, Now), catalog);

        Assert.Equal(selection.Pack, read.Pack);
        Assert.Equal("home-projectivy", read.Home);
        Assert.Equal("dns-adguard", read.Dns);
        var choices = read.ToChoices(catalog);
        Assert.True(choices.ModelList);
        Assert.Contains("install-vlc", choices.Recipes);
    }

    [Fact]
    public void Help_profile_with_hand_picked_recipes()
    {
        var read = HelpProfiles.Read(HelpProfiles.Write(new SetupSelection(null, ["install-vlc", "install-vlc"]), Now), Starter());

        Assert.Null(read.Pack);
        Assert.Equal(["install-vlc"], read.Recipes);
        Assert.False(read.ToChoices(Starter()).ModelList);
    }

    [Theory]
    [InlineData("""{"format":"clairbox-help-profile","version":1,"created":"2026-11-27T20:00:00Z","choices":{"pack":"nope"}}""", HelpProfileError.Unknown)]
    [InlineData("""{"format":"clairbox-help-profile","version":1,"created":"2026-11-27T20:00:00Z","choices":{"pack":null,"recipes":["debloat-mibox3"]}}""", HelpProfileError.Unknown)]
    [InlineData("""{"format":"clairbox-help-profile","version":1,"created":"2026-11-27T20:00:00Z","choices":{"pack":null,"dns":"home-projectivy"}}""", HelpProfileError.Unknown)]
    [InlineData("""{"format":"clairbox-help-profile","version":1,"created":"2026-11-27T20:00:00Z","choices":{"pack":"essential"},"shell":"rm -rf /"}""", HelpProfileError.NotAProfile)]
    [InlineData("""{"format":"clairbox-help-profile","version":1,"created":"2026-11-27T20:00:00Z","choices":{"pack":"essential","url":"http://x"}}""", HelpProfileError.NotAProfile)]
    [InlineData("""{"format":"something-else","version":1,"created":"2026-11-27T20:00:00Z","choices":{"pack":"essential"}}""", HelpProfileError.NotAProfile)]
    [InlineData("""{"format":"clairbox-help-profile","version":9,"created":"2026-11-27T20:00:00Z","choices":{"pack":"essential"}}""", HelpProfileError.Newer)]
    [InlineData("not json", HelpProfileError.NotAProfile)]
    public void Bad_help_profiles_are_refused(string json, HelpProfileError expected)
    {
        var error = Assert.Throws<HelpProfileException>(() => HelpProfiles.Read(Encoding.UTF8.GetBytes(json), Starter()));
        Assert.Equal(expected, error.Error);
    }

    [Fact]
    public void Huge_help_profile_is_refused()
    {
        var error = Assert.Throws<HelpProfileException>(() => HelpProfiles.Read(new byte[HelpProfiles.MaxBytes + 1], Starter()));
        Assert.Equal(HelpProfileError.TooLarge, error.Error);
    }

    [Fact]
    public void Hand_picked_recipes_leave_out_model_lists_homes_and_dns()
    {
        var plain = Starter().PlainRecipes.Select(recipe => recipe.Id).ToList();

        Assert.Contains("install-vlc", plain);
        Assert.DoesNotContain(plain, id => id.StartsWith("debloat-", StringComparison.Ordinal) || id.StartsWith("dns-", StringComparison.Ordinal) || id.StartsWith("home-", StringComparison.Ordinal));
    }

    [Fact]
    public void Our_player_is_a_pinned_apk_offered_on_every_box()
    {
        var app = Starter().FindApp("novafast")!;

        Assert.Equal(InstallMethods.Apk, app.Install.Method);
        Assert.Equal("novafast.tv", app.Install.Url!.Host);
        Assert.Equal(64, app.Install.Sha256!.Length);
        FireTv();
        var plan = SetupPlanner.Plan(Starter(), new Devices.DeviceProfile(Serial, "Amazon", "AFTKRT", "11", 30, Devices.DeviceFamily.FireOs, "8.1.0.3", 4L << 30, null, new HashSet<Devices.SuspicionSignal>()), [], "novafast");
        Assert.Contains(plan.Steps, step => step.Step is InstallAppStep { AppId: "novafast" });
    }

    [Fact]
    public async Task Dns_passes_where_ping_replies_are_dropped()
    {
        MiBox3();
        _box.DropsPing = true;
        var report = await Check.RunAsync(Serial, Starter(), new DeviceCheckOptions(new SetupChoices([], DnsRecipe: "dns-adguard"), Reboot: true), Reboot);

        Assert.True(report.Passed, report.ToMarkdown(Now));
    }

    [Fact]
    public async Task Box_without_a_store_app_skips_store_installs()
    {
        MiBox3();
        _box.NoStoreApp = true;
        var report = await Check.RunAsync(Serial, Starter(), new DeviceCheckOptions(new SetupChoices(["install-vlc"])));

        Assert.True(report.Passed, report.ToMarkdown(Now));
        Assert.Contains(report.Lines, line => line.Text.Contains("NoStoreOnBox", StringComparison.Ordinal));
    }

    private sealed class NoApks : IApkSource
    {
        public Task<string> FetchAsync(CatalogApp app, CancellationToken cancellationToken = default) =>
            throw new IOException("no download in tests");
    }
}
