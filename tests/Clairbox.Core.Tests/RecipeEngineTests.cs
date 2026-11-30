using Clairbox.Core.Apks;
using Clairbox.Core.Catalog;
using Clairbox.Core.Devices;
using Clairbox.Core.Recipes;
using Clairbox.Core.Tests.Fakes;

namespace Clairbox.Core.Tests;

public sealed class RecipeEngineTests
{
    private const string Device = "abc123";
    private static readonly LocalizedText Text = new("Title", "Titre");

    private readonly FakeBox _box = new();
    private readonly MemoryJournalStore _journal = new();
    private readonly FakeApkSource _apks = new();

    private RecipeEngine Engine => new(_box, _journal, _apks);

    private static DeviceProfile Profile(DeviceFamily family = DeviceFamily.GoogleTv, int sdk = 31) =>
        new("192.168.1.20:5555", "Google", "Chromecast", "12", sdk, family, null, null, null, new HashSet<SuspicionSignal>());

    private static CatalogDocument Catalog(params CatalogApp[] apps) =>
        new(1, 1, DateTimeOffset.UtcNow.AddDays(30), apps, []);

    private static CatalogRecipe Recipe(params RecipeStep[] steps) => new("test", Text, Text, steps);

    private static readonly CatalogApp Vlc = new("vlc", "VLC", "VideoLAN", "org.videolan.vlc", new AppInstall(InstallMethods.Store, [Stores.GooglePlay, Stores.AmazonAppstore]));

    private static readonly CatalogApp ApkApp = new(
        "player", "Player", "Publisher", "com.example.player",
        new AppInstall(InstallMethods.Apk, null, new Uri("https://example.org/player.apk"), new string('a', 64), 10));

    [Fact]
    public async Task DisableIsJournaledAndUndone()
    {
        _box.Installed.Add("com.example.ads");
        var report = await Engine.ApplyAsync(Profile(), Device, Catalog(), Recipe(new DisablePackageStep("com.example.ads")));

        Assert.True(report.Succeeded);
        Assert.Equal(StepOutcome.Applied, report.Steps[0].Outcome);
        Assert.Contains("com.example.ads", _box.Disabled);
        Assert.Contains("pm disable-user --user 0 com.example.ads", _box.Commands);
        Assert.Equal(JournalStatus.Done, Assert.Single(_journal.Read(Device)).Status);

        var rollback = await Engine.RollbackAsync(Profile().Serial, Device);

        Assert.True(rollback.Succeeded);
        Assert.Equal(1, rollback.Undone);
        Assert.DoesNotContain("com.example.ads", _box.Disabled);
        Assert.Empty(Engine.ActiveChanges(Device));
    }

    [Fact]
    public async Task ProtectedPackageIsNeverDisabled()
    {
        _box.Installed.Add("com.android.vending");
        var report = await Engine.ApplyAsync(Profile(), Device, Catalog(), Recipe(new DisablePackageStep("com.android.vending")));

        Assert.False(report.Succeeded);
        Assert.Empty(_box.Disabled);
        Assert.Empty(_journal.Read(Device));
    }

    [Fact]
    public async Task MissingOrAlreadyDisabledPackagesAreSkipped()
    {
        _box.Installed.Add("com.example.off");
        _box.Disabled.Add("com.example.off");
        var report = await Engine.ApplyAsync(
            Profile(), Device, Catalog(),
            Recipe(new DisablePackageStep("com.example.absent"), new DisablePackageStep("com.example.off")));

        Assert.All(report.Steps, step => Assert.Equal(StepOutcome.Skipped, step.Outcome));
        Assert.Empty(_journal.Read(Device));
    }

    [Fact]
    public async Task SettingRestoresPreviousValueOrDeletesIt()
    {
        _box.Settings["global/private_dns_mode"] = "opportunistic";
        var recipe = Recipe(
            new SetSettingStep("global", "private_dns_mode", "hostname"),
            new SetSettingStep("global", "private_dns_specifier", "dns.adguard-dns.com"));

        var report = await Engine.ApplyAsync(Profile(), Device, Catalog(), recipe);

        Assert.True(report.Succeeded);
        Assert.Equal("hostname", _box.Settings["global/private_dns_mode"]);
        Assert.Equal("dns.adguard-dns.com", _box.Settings["global/private_dns_specifier"]);

        await Engine.RollbackAsync(Profile().Serial, Device);

        Assert.Equal("opportunistic", _box.Settings["global/private_dns_mode"]);
        Assert.False(_box.Settings.ContainsKey("global/private_dns_specifier"));
        Assert.Contains("settings delete global private_dns_specifier", _box.Commands);
    }

    [Fact]
    public async Task SettingOutsideTheListIsRefused()
    {
        var report = await Engine.ApplyAsync(Profile(), Device, Catalog(), Recipe(new SetSettingStep("global", "adb_enabled", "1")));

        Assert.False(report.Succeeded);
        Assert.DoesNotContain(_box.Commands, command => command.StartsWith("settings put", StringComparison.Ordinal));
    }

    [Fact]
    public async Task PrivateDnsIsSkippedOnFireOs()
    {
        var report = await Engine.ApplyAsync(
            Profile(DeviceFamily.FireOs, 28), Device, Catalog(), Recipe(new SetSettingStep("global", "private_dns_mode", "hostname")));

        Assert.Equal(StepOutcome.Skipped, report.Steps[0].Outcome);
        Assert.Empty(_box.Settings);
    }

    [Fact]
    public async Task StoreInstallOpensThePageThenIsConfirmedAndUndone()
    {
        var report = await Engine.ApplyAsync(Profile(), Device, Catalog(Vlc), Recipe(new InstallAppStep("vlc")));

        Assert.Equal(StepOutcome.WaitingForUser, report.Steps[0].Outcome);
        Assert.Contains("am start -a android.intent.action.VIEW -d market://details?id=org.videolan.vlc", _box.Commands);
        Assert.False(await Engine.ConfirmStoreInstallAsync(Profile(), Device, "test", Vlc));

        _box.Installed.Add("org.videolan.vlc");
        Assert.True(await Engine.ConfirmStoreInstallAsync(Profile(), Device, "test", Vlc));
        Assert.True(await Engine.ConfirmStoreInstallAsync(Profile(), Device, "test", Vlc));
        Assert.Single(Engine.ActiveChanges(Device));

        await Engine.RollbackAsync(Profile().Serial, Device);

        Assert.DoesNotContain("org.videolan.vlc", _box.Installed);
    }

    [Fact]
    public async Task FireOsOpensTheAmazonAppstore()
    {
        await Engine.ApplyAsync(Profile(DeviceFamily.FireOs, 28), Device, Catalog(Vlc), Recipe(new InstallAppStep("vlc")));

        Assert.Contains("am start -a android.intent.action.VIEW -d amzn://apps/android?p=org.videolan.vlc", _box.Commands);
    }

    [Fact]
    public async Task AppAlreadyThereIsNotTouchedNorUninstalledOnUndo()
    {
        _box.Installed.Add("org.videolan.vlc");
        var report = await Engine.ApplyAsync(Profile(), Device, Catalog(Vlc), Recipe(new InstallAppStep("vlc")));
        await Engine.RollbackAsync(Profile().Serial, Device);

        Assert.Equal(StepOutcome.Skipped, report.Steps[0].Outcome);
        Assert.Contains("org.videolan.vlc", _box.Installed);
    }

    [Fact]
    public async Task ApkInstallIsVerifiedJournaledAndUndone()
    {
        _box.ApkPackages[FakeApkSource.PathFor(ApkApp)] = ApkApp.Package;
        var report = await Engine.ApplyAsync(Profile(), Device, Catalog(ApkApp), Recipe(new InstallAppStep("player")));

        Assert.Equal(StepOutcome.Applied, report.Steps[0].Outcome);
        Assert.Contains(ApkApp.Package, _box.Installed);

        await Engine.RollbackAsync(Profile().Serial, Device);

        Assert.DoesNotContain(ApkApp.Package, _box.Installed);
    }

    [Fact]
    public async Task ApkThatFailsVerificationStopsTheRecipe()
    {
        _apks.Fail = true;
        _box.Installed.Add("com.example.ads");
        var report = await Engine.ApplyAsync(
            Profile(), Device, Catalog(ApkApp),
            Recipe(new InstallAppStep("player"), new DisablePackageStep("com.example.ads")));

        Assert.Single(report.Steps);
        Assert.Equal(StepOutcome.Failed, report.Steps[0].Outcome);
        Assert.Empty(_box.Disabled);
        Assert.DoesNotContain(_box.Commands, command => command.StartsWith("install", StringComparison.Ordinal));
    }

    [Fact]
    public async Task FailedCommandIsJournaledAsFailedAndStops()
    {
        _box.Installed.Add("com.example.a");
        _box.Installed.Add("com.example.b");
        _box.FailOn = "pm disable-user --user 0 com.example.a";
        var report = await Engine.ApplyAsync(
            Profile(), Device, Catalog(),
            Recipe(new DisablePackageStep("com.example.a"), new DisablePackageStep("com.example.b")));

        Assert.Single(report.Steps);
        Assert.Equal(JournalStatus.Failed, Assert.Single(_journal.Read(Device)).Status);
        Assert.Empty(Engine.ActiveChanges(Device));
    }

    [Fact]
    public async Task PendingEntryLeftByACrashIsUndone()
    {
        _box.Installed.Add("com.example.ads");
        _box.Disabled.Add("com.example.ads");
        _journal.Append(Device, new JournalEntry(
            "x", DateTimeOffset.UtcNow, "test", "Disabled com.example.ads", new EnablePackageUndo("com.example.ads"), JournalStatus.Pending));

        var rollback = await Engine.RollbackAsync(Profile().Serial, Device);

        Assert.Equal(1, rollback.Undone);
        Assert.Empty(_box.Disabled);
    }

    [Fact]
    public async Task RollbackRunsNewestFirst()
    {
        _box.Installed.Add("com.example.a");
        _box.Installed.Add("com.example.b");
        await Engine.ApplyAsync(Profile(), Device, Catalog(), Recipe(new DisablePackageStep("com.example.a"), new DisablePackageStep("com.example.b")));
        _box.Commands.Clear();

        await Engine.RollbackAsync(Profile().Serial, Device);

        var enables = _box.Commands.Where(command => command.StartsWith("pm enable", StringComparison.Ordinal)).ToList();
        Assert.Equal(["pm enable com.example.b", "pm enable com.example.a"], enables);
    }

    private sealed class FakeApkSource : IApkSource
    {
        public bool Fail { get; set; }

        public static string PathFor(CatalogApp app) => $"/cache/{app.Id}.apk";

        public Task<string> FetchAsync(CatalogApp app, CancellationToken cancellationToken = default) =>
            Fail ? throw new ApkVerificationException("hash mismatch") : Task.FromResult(PathFor(app));
    }
}
