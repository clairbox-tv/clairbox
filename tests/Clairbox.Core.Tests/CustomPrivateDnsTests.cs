using System.Text;
using Clairbox.Core.Adb;
using Clairbox.Core.Apks;
using Clairbox.Core.Catalog;
using Clairbox.Core.Devices;
using Clairbox.Core.Diagnostics;
using Clairbox.Core.Recipes;
using Clairbox.Core.Setup;
using Clairbox.Core.Tests.Fakes;

namespace Clairbox.Core.Tests;

public sealed class CustomPrivateDnsTests
{
    private const string Serial = "10.0.0.2:5555";
    private const string DeviceId = "abc123";
    private static readonly DateTimeOffset Now = new(2026, 11, 30, 12, 0, 0, TimeSpan.Zero);

    private readonly FakeBox _box = new();
    private readonly MemoryJournalStore _journal = new();

    private static CatalogDocument Starter()
    {
        var dir = new DirectoryInfo(AppContext.BaseDirectory);
        while (!File.Exists(Path.Combine(dir!.FullName, "Clairbox.sln")))
        {
            dir = dir.Parent;
        }

        return CatalogLoader.Load(File.ReadAllBytes(Path.Combine(dir.FullName, "catalog", "catalog.json")), null, null, true, 0, Now).Document;
    }

    private static DeviceProfile Box(DeviceFamily family = DeviceFamily.GoogleTv, string model = "MIBOX3", int sdk = 31) =>
        new(Serial, "Xiaomi", model, "12", sdk, family, null, 4L << 30, "com.google.android.tvlauncher/.MainActivity",
            new HashSet<SuspicionSignal>(), "once");

    [Theory]
    [InlineData("dns.quad9.net", "dns.quad9.net")]
    [InlineData("  DNS.Quad9.NET \r\n", "dns.quad9.net")]
    [InlineData("abc123.dns.nextdns.io", "abc123.dns.nextdns.io")]
    [InlineData("xn--bcher-kva.example", "xn--bcher-kva.example")]
    [InlineData("a-b.c-d.example", "a-b.c-d.example")]
    [InlineData("1abc.example", "1abc.example")]
    [InlineData("bücher.example", "xn--bcher-kva.example")]
    public void Valid_host_names_come_out_lower_case_and_safe(string input, string expected)
    {
        Assert.True(PrivateDnsHost.TryParse(input, out var host, out _));
        Assert.Equal(expected, host.Value);
        Assert.True(ShellToken.IsSafe(host.Value));
        Assert.Equal(expected, PrivateDnsHost.Normalize(input));
    }

    [Theory]
    [InlineData(null, PrivateDnsHostError.Empty)]
    [InlineData("", PrivateDnsHostError.Empty)]
    [InlineData("   ", PrivateDnsHostError.Empty)]
    [InlineData("1.1.1.1", PrivateDnsHostError.IpAddress)]
    [InlineData("8.8.8.8 ", PrivateDnsHostError.IpAddress)]
    [InlineData("999.1.1.1", PrivateDnsHostError.IpAddress)]
    [InlineData("2606:4700:4700::1111", PrivateDnsHostError.IpAddress)]
    [InlineData("[2606:4700:4700::1111]", PrivateDnsHostError.IpAddress)]
    [InlineData("::1", PrivateDnsHostError.IpAddress)]
    [InlineData("dns quad9.net", PrivateDnsHostError.NotJustAName)]
    [InlineData("dns.quad9.net extra", PrivateDnsHostError.NotJustAName)]
    [InlineData("https://dns.quad9.net", PrivateDnsHostError.NotJustAName)]
    [InlineData("tls://dns.quad9.net", PrivateDnsHostError.NotJustAName)]
    [InlineData("dns.quad9.net/dns-query", PrivateDnsHostError.NotJustAName)]
    [InlineData("dns.quad9.net:853", PrivateDnsHostError.NotJustAName)]
    [InlineData("user@dns.quad9.net", PrivateDnsHostError.NotJustAName)]
    [InlineData("dns.quad9.net?x=1", PrivateDnsHostError.NotJustAName)]
    [InlineData("dns.quad9.net;reboot", PrivateDnsHostError.BadCharacters)]
    [InlineData("dns$(id).example", PrivateDnsHostError.BadCharacters)]
    [InlineData("dns_quad9.example", PrivateDnsHostError.BadCharacters)]
    [InlineData("-dns.example", PrivateDnsHostError.BadShape)]
    [InlineData("dns-.example", PrivateDnsHostError.BadShape)]
    [InlineData("dns.-example", PrivateDnsHostError.BadShape)]
    [InlineData("localhost", PrivateDnsHostError.BadShape)]
    [InlineData("dns..quad9.net", PrivateDnsHostError.BadShape)]
    [InlineData(".dns.quad9.net", PrivateDnsHostError.BadShape)]
    [InlineData("dns.quad9.net.", PrivateDnsHostError.BadShape)]
    public void Everything_else_is_refused_with_a_reason(string? input, PrivateDnsHostError expected)
    {
        Assert.False(PrivateDnsHost.TryParse(input, out var host, out var error));
        Assert.Equal(expected, error);
        Assert.Null(host.Value);
        Assert.Null(PrivateDnsHost.Normalize(input));
    }

    [Fact]
    public void Label_and_total_length_limits_hold()
    {
        var label63 = new string('a', 63);
        Assert.True(PrivateDnsHost.TryParse($"{label63}.example", out _, out _));
        Assert.False(PrivateDnsHost.TryParse($"{label63}a.example", out _, out var tooLongLabel));
        Assert.Equal(PrivateDnsHostError.BadShape, tooLongLabel);

        // 63 + 1 + 63 + 1 + 63 + 1 + 61 = 253 characters.
        var longest = string.Join('.', label63, label63, label63, new string('b', 61));
        Assert.Equal(253, longest.Length);
        Assert.True(PrivateDnsHost.TryParse(longest, out _, out _));
        Assert.False(PrivateDnsHost.TryParse(longest + "b", out _, out var tooLong));
        Assert.Equal(PrivateDnsHostError.BadShape, tooLong);
    }

    [Fact]
    public void Invalid_international_names_are_refused()
    {
        Assert.False(PrivateDnsHost.TryParse("dns_é.example", out _, out var error));
        Assert.Equal(PrivateDnsHostError.BadCharacters, error);
    }

    [Fact]
    public void Custom_steps_are_the_catalog_dns_steps_with_another_host()
    {
        var catalog = Starter();
        Assert.True(PrivateDnsHost.TryParse("dns.adguard-dns.com", out var host, out _));

        Assert.Equal(catalog.FindRecipe("dns-adguard")!.Steps, PrivateDnsSteps.For(host));
        Assert.Equal(PrivateDnsSteps.For(host), CustomPrivateDns.Recipe(host).Steps);
    }

    [Fact]
    public void Custom_dns_comes_last_with_the_same_steps_and_is_never_in_the_catalog()
    {
        var catalog = Starter();
        Assert.Null(catalog.FindRecipe(CustomPrivateDns.RecipeId));
        Assert.DoesNotContain(catalog.Dns!, id => id == CustomPrivateDns.RecipeId);

        var choices = new SetupChoices(["install-vlc"], DnsRecipe: CustomPrivateDns.RecipeId, CustomDnsHost: "DNS.Quad9.net");
        var plan = SetupPlanner.Plan(catalog, Box(), choices);

        Assert.Equal(
            [new SetSettingStep("global", "private_dns_specifier", "dns.quad9.net"), new SetSettingStep("global", "private_dns_mode", "hostname"), new CheckInternetStep()],
            plan.Steps.TakeLast(3).Select(step => step.Step));
        Assert.All(plan.Steps.TakeLast(3), step => Assert.Equal("dns-custom", step.RecipeId));
    }

    [Fact]
    public void Custom_dns_is_left_out_where_private_dns_is_not_offered()
    {
        var choices = new SetupChoices([], DnsRecipe: CustomPrivateDns.RecipeId, CustomDnsHost: "dns.quad9.net");

        var fire = SetupPlanner.Plan(Starter(), Box(DeviceFamily.FireOs, "AFTKM", 30), choices);
        var old = SetupPlanner.Plan(Starter(), Box(sdk: 26), choices);

        Assert.DoesNotContain(fire.Steps, step => step.RecipeId == "dns-custom");
        Assert.DoesNotContain(old.Steps, step => step.RecipeId == "dns-custom");
        Assert.Contains(PlanWarning.StepsLeftOut, fire.Warnings);
        Assert.Contains(PlanWarning.StepsLeftOut, old.Warnings);
    }

    [Theory]
    [InlineData("1.1.1.1")]
    [InlineData("https://dns.quad9.net")]
    [InlineData(null)]
    public void An_invalid_custom_host_never_reaches_the_plan(string? host)
    {
        var plan = SetupPlanner.Plan(Starter(), Box(), new SetupChoices([], DnsRecipe: CustomPrivateDns.RecipeId, CustomDnsHost: host));

        Assert.True(plan.IsEmpty);
        Assert.Contains(PlanWarning.StepsLeftOut, plan.Warnings);
    }

    [Fact]
    public async Task Custom_dns_that_cuts_the_internet_is_put_back()
    {
        var catalog = Starter();
        _box.Settings["global/private_dns_mode"] = "opportunistic";
        _box.Settings["global/private_dns_specifier"] = "old.example.net";
        _box.Internet = false;
        var engine = new RecipeEngine(_box, _journal, new NoApks()) { InternetRetryDelay = TimeSpan.Zero };
        var plan = SetupPlanner.Plan(catalog, Box(), new SetupChoices([], DnsRecipe: CustomPrivateDns.RecipeId, CustomDnsHost: "dns.quad9.net"));

        StepResult? last = null;
        foreach (var planned in plan.Steps)
        {
            last = await engine.ApplyStepAsync(Box(), DeviceId, catalog, planned.RecipeId, planned.Step);
        }

        Assert.Equal(StepFailure.NoInternet, last!.Failure);
        Assert.Equal("dns.quad9.net", _box.Settings["global/private_dns_specifier"]);
        var undo = await engine.UndoRecipeAsync(Serial, DeviceId, CustomPrivateDns.RecipeId);

        Assert.Equal(2, undo.Undone);
        Assert.Equal("opportunistic", _box.Settings["global/private_dns_mode"]);
        Assert.Equal("old.example.net", _box.Settings["global/private_dns_specifier"]);
    }

    [Fact]
    public void Catalog_may_not_use_the_reserved_id()
    {
        var catalog = Starter();
        var dns = catalog.FindRecipe("dns-adguard")!;
        var broken = catalog with { Recipes = [.. catalog.Recipes, dns with { Id = CustomPrivateDns.RecipeId }] };

        Assert.Contains(CatalogValidator.Validate(broken), error => error.Contains("reserved", StringComparison.Ordinal));
    }

    [Fact]
    public void Help_profile_keeps_the_custom_host_and_stays_compatible()
    {
        var catalog = Starter();
        var selection = new SetupSelection("essential", Dns: CustomPrivateDns.RecipeId, DnsHost: "ABC.dns.nextdns.io");

        var bytes = HelpProfiles.Write(selection, Now);
        var read = HelpProfiles.Read(bytes, catalog);

        Assert.Equal("abc.dns.nextdns.io", read.DnsHost);
        Assert.Equal("dns-custom", read.ToChoices(catalog).DnsRecipe);
        Assert.Equal("abc.dns.nextdns.io", read.ToChoices(catalog).CustomDnsHost);
        Assert.Contains("\"version\": 2", Encoding.UTF8.GetString(bytes), StringComparison.Ordinal);

        // Profiles without a custom host are still written as version 1 and without the new field.
        var plain = Encoding.UTF8.GetString(HelpProfiles.Write(new SetupSelection("essential", Dns: "dns-adguard"), Now));
        Assert.Contains("\"version\": 1", plain, StringComparison.Ordinal);
        Assert.DoesNotContain("dnsHost", plain, StringComparison.Ordinal);

        // An older file (no dnsHost) still reads.
        const string old = """{"format":"clairbox-help-profile","version":1,"created":"2026-11-27T20:00:00Z","choices":{"pack":"essential","dns":"dns-adguard"}}""";
        Assert.Null(HelpProfiles.Read(Encoding.UTF8.GetBytes(old), catalog).DnsHost);
    }

    [Theory]
    [InlineData("""{"pack":"essential","dns":"dns-custom"}""")]
    [InlineData("""{"pack":"essential","dns":"dns-custom","dnsHost":"1.1.1.1"}""")]
    [InlineData("""{"pack":"essential","dns":"dns-custom","dnsHost":"https://dns.quad9.net"}""")]
    public void Help_profile_with_a_bad_custom_host_is_refused(string choices)
    {
        var json = "{\"format\":\"clairbox-help-profile\",\"version\":2,\"created\":\"2026-11-27T20:00:00Z\",\"choices\":" + choices + "}";

        var error = Assert.Throws<HelpProfileException>(() => HelpProfiles.Read(Encoding.UTF8.GetBytes(json), Starter()));
        Assert.Equal(HelpProfileError.Unknown, error.Error);
    }

    [Fact]
    public async Task Device_check_of_an_unknown_provider_checks_state_and_internet_without_failing()
    {
        _box.Props["ro.product.manufacturer"] = "Xiaomi";
        _box.Props["ro.product.model"] = "MIBOX3";
        _box.Props["ro.product.device"] = "once";
        _box.Props["ro.build.version.release"] = "9";
        _box.Props["ro.build.version.sdk"] = "28";
        _box.Props["ro.build.tags"] = "release-keys";
        _box.Features.Add("android.software.leanback");
        _box.Installed.UnionWith(["com.android.vending", "com.google.android.tvlauncher", "com.android.tv.settings"]);
        var check = new DeviceCheck(_box, _journal, new NoApks()) { InternetRetryDelay = TimeSpan.Zero };

        var report = await check.RunAsync(Serial, Starter(), new DeviceCheckOptions(new SetupChoices([], DnsRecipe: CustomPrivateDns.RecipeId, CustomDnsHost: "dns.quad9.net")));

        Assert.True(report.Passed, report.ToMarkdown(Now));
        Assert.Contains(report.Lines, line => line.Text.Contains("Private DNS state after the run", StringComparison.Ordinal));
        Assert.Contains(report.Lines, line => line.Text.Contains("Internet OK", StringComparison.Ordinal));
        Assert.Contains(report.Lines, line => line.Text.Contains("Box is back to its starting state", StringComparison.Ordinal));
    }

    private sealed class NoApks : IApkSource
    {
        public Task<string> FetchAsync(CatalogApp app, CancellationToken cancellationToken = default) =>
            throw new IOException("no download in tests");
    }
}
