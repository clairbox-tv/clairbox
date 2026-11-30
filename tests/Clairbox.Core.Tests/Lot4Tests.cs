using Clairbox.Core.Apks;
using Clairbox.Core.Catalog;
using Clairbox.Core.Devices;
using Clairbox.Core.Recipes;
using Clairbox.Core.Setup;
using Clairbox.Core.Tests.Fakes;

namespace Clairbox.Core.Tests;

public sealed class Lot4Tests
{
    private const string Device = "abc123";
    private static readonly DateTimeOffset Now = new(2026, 11, 27, 12, 0, 0, TimeSpan.Zero);
    private static readonly LocalizedText Text = new("T", "T");

    private readonly FakeBox _box = new();
    private readonly MemoryJournalStore _journal = new();

    private RecipeEngine Engine => new(_box, _journal, new NoApks()) { InternetRetryDelay = TimeSpan.Zero };

    private static DeviceProfile Box(DeviceFamily family = DeviceFamily.AndroidTv, string device = "once", string model = "MIBOX3", int sdk = 28) =>
        new("10.0.0.2:5555", "Xiaomi", model, "9", sdk, family, null, 4L << 30, "com.google.android.tvlauncher/.MainActivity",
            new HashSet<SuspicionSignal>(), device);

    private static CatalogDocument Starter()
    {
        var dir = new DirectoryInfo(AppContext.BaseDirectory);
        while (!File.Exists(Path.Combine(dir!.FullName, "Clairbox.sln")))
        {
            dir = dir.Parent;
        }

        return CatalogLoader.Load(File.ReadAllBytes(Path.Combine(dir.FullName, "catalog", "catalog.json")), null, null, true, 0, Now).Document;
    }

    private async Task<StepResult> Disable(string package)
    {
        _box.Installed.Add(package);
        return await Engine.ApplyStepAsync(Box(), Device, Starter(), "r", new DisablePackageStep(package));
    }

    [Fact]
    public async Task AppsThatOpenHomeInputsOrSettingsAreNeverDisabled()
    {
        _box.HomeApps.Add("com.vendor.home");
        _box.InputApps.Add("com.vendor.inputs");
        _box.SettingsApps.Add("com.vendor.settings");

        foreach (var package in new[] { "com.vendor.home", "com.vendor.inputs", "com.vendor.settings" })
        {
            var result = await Disable(package);
            Assert.Equal(StepOutcome.Skipped, result.Outcome);
            Assert.Equal(StepFailure.Protected, result.Failure);
        }

        Assert.Empty(_box.Disabled);
    }

    [Fact]
    public async Task TvInputDriverIsNeverDisabled()
    {
        _box.TvInputDrivers.Add("com.vendor.hdmi");

        var result = await Disable("com.vendor.hdmi");

        Assert.Equal(StepFailure.Protected, result.Failure);
        Assert.Empty(_box.Disabled);
    }

    [Fact]
    public async Task NothingIsDisabledWhenTheBoxCannotSayWhatItNeeds()
    {
        _box.SettingsApps.Clear();

        var result = await Disable("com.vendor.ads");

        Assert.Equal(StepFailure.CannotCheck, result.Failure);
        Assert.Empty(_box.Disabled);
    }

    [Fact]
    public async Task OrdinaryAdServiceIsDisabled()
    {
        var result = await Disable("com.vendor.ads");

        Assert.Equal(StepOutcome.Applied, result.Outcome);
        Assert.Contains("com.vendor.ads", _box.Disabled);
    }

    [Fact]
    public void CorePackagesAndAppsPeopleUseAreGuarded()
    {
        Assert.True(Safety.IsProtected("com.android.permissioncontroller"));
        Assert.True(Safety.IsProtected("com.google.android.overlay.modules.ext.services"));
        Assert.True(Safety.IsProtected("com.android.providers.media"));
        Assert.False(Safety.IsProtected("com.android.providers.calendar"));
        Assert.True(Safety.IsKeptByDefault("com.netflix.ninja"));
        Assert.True(Safety.IsKeptByDefault("com.google.android.katniss"));
        Assert.False(Safety.IsKeptByDefault("com.google.android.feedback"));
    }

    [Fact]
    public void MiBox3GetsItsTestedListWithoutProtectedOrKeptApps()
    {
        var catalog = Starter();
        var pack = catalog.AllPacks.Single(p => p.ModelList);

        var plan = SetupPlanner.Plan(catalog, Box(), new SetupChoices(pack.Recipes, ModelList: true));

        var disabled = plan.Steps.Select(s => s.Step).OfType<DisablePackageStep>().Select(s => s.Package).ToList();
        Assert.Contains("com.miui.tv.analytics", disabled);
        Assert.DoesNotContain("com.netflix.ninja", disabled);
        Assert.DoesNotContain("com.google.android.tvlauncher", disabled);
        Assert.DoesNotContain(plan.Warnings, w => w == PlanWarning.NoModelList);
        Assert.Single(plan.ModelLists);
    }

    [Fact]
    public void ImportedListsAreAllValidAndAttributed()
    {
        var lists = Starter().ModelRecipes;

        Assert.True(lists.Count > 300);
        Assert.All(lists, list => Assert.StartsWith("cleanyourtv@", list.Source, StringComparison.Ordinal));
        Assert.All(lists.SelectMany(l => l.Steps).OfType<DisablePackageStep>(), step =>
        {
            Assert.False(Safety.IsProtected(step.Package));
            Assert.False(Safety.IsKeptByDefault(step.Package));
        });
    }

    [Fact]
    public void UnknownModelIsWarned()
    {
        var plan = SetupPlanner.Plan(Starter(), Box(device: "nothing", model: "Nothing 1"), new SetupChoices([], ModelList: true));

        Assert.Contains(PlanWarning.NoModelList, plan.Warnings);
        Assert.True(plan.IsEmpty);
    }

    [Fact]
    public void SeveralListsForOneBoxOnlyKeepWhatTheyShare()
    {
        var a = new CatalogRecipe("debloat-a", Text, Text, [new DisablePackageStep("com.x.one"), new DisablePackageStep("com.x.two")], new RecipeMatch(["dev"], []));
        var b = new CatalogRecipe("debloat-b", Text, Text, [new DisablePackageStep("com.x.two")], new RecipeMatch(["DEV"], []));
        var catalog = new CatalogDocument(1, 1, Now.AddDays(9), [], [a, b]);

        var plan = SetupPlanner.Plan(catalog, Box(device: "dev"), new SetupChoices([], ModelList: true));

        Assert.Equal("com.x.two", ((DisablePackageStep)Assert.Single(plan.Steps).Step).Package);
    }

    [Fact]
    public void DnsComesLastAndIsLeftOutOnFireTv()
    {
        var catalog = Starter();
        var choices = new SetupChoices(["install-vlc"], HomeRecipe: "home-projectivy", PlayerAppId: "kodi", DnsRecipe: "dns-adguard");

        var plan = SetupPlanner.Plan(catalog, Box(DeviceFamily.GoogleTv, sdk: 31), choices);
        var fire = SetupPlanner.Plan(catalog, Box(DeviceFamily.FireOs, "karat", "AFTKM", 30), choices);

        Assert.IsType<CheckInternetStep>(plan.Steps[^1].Step);
        Assert.Contains(plan.Steps, s => s.Step is InstallAppStep { AppId: "projectivy" });
        Assert.DoesNotContain(fire.Steps, s => s.RecipeId == "dns-adguard");
    }

    [Fact]
    public async Task DnsThatCutsTheInternetIsUndone()
    {
        var catalog = Starter();
        var dns = catalog.FindRecipe("dns-adguard")!;
        _box.Settings["global/private_dns_mode"] = "opportunistic";
        _box.Internet = false;
        StepResult? last = null;
        foreach (var step in dns.Steps)
        {
            last = await Engine.ApplyStepAsync(Box(DeviceFamily.GoogleTv, sdk: 31), Device, catalog, dns.Id, step);
        }

        Assert.Equal(StepFailure.NoInternet, last!.Failure);
        var undo = await Engine.UndoRecipeAsync(Box().Serial, Device, dns.Id);

        Assert.Equal(2, undo.Undone);
        Assert.Equal("opportunistic", _box.Settings["global/private_dns_mode"]);
        Assert.False(_box.Settings.ContainsKey("global/private_dns_specifier"));
    }

    [Fact]
    public async Task InternetCheckWaitsForALateValidation()
    {
        _box.InternetFailuresFirst = 2;

        var result = await Engine.ApplyStepAsync(Box(), Device, Starter(), "dns", new CheckInternetStep());

        Assert.Equal(StepOutcome.Applied, result.Outcome);
    }

    [Fact]
    public void ModelListThatDisablesAnAppPeopleUseIsRefused()
    {
        var bad = new CatalogRecipe("debloat-x", Text, Text, [new DisablePackageStep("com.netflix.ninja")], new RecipeMatch(["x1"], []));
        var catalog = Starter() with { Recipes = [.. Starter().Recipes, bad] };

        Assert.NotEmpty(CatalogValidator.Validate(catalog));
    }

    [Fact]
    public void DnsRecipeMustEndWithAnInternetCheck()
    {
        var catalog = Starter();
        var dns = catalog.FindRecipe("dns-adguard")!;
        var broken = catalog with { Recipes = [.. catalog.Recipes.Where(r => r.Id != dns.Id), dns with { Steps = dns.Steps.Take(2).ToList() }] };

        Assert.NotEmpty(CatalogValidator.Validate(broken));
    }

    [Fact]
    public void HandlerLinesAreParsed()
    {
        var handlers = RecipeEngine.ParseHandlers("priority=0 preferredOrder=0\n  com.google.android.tvlauncher/.MainActivity\r\nNo activities\n");

        Assert.Equal(["com.google.android.tvlauncher"], handlers);
    }

    private sealed class NoApks : IApkSource
    {
        public Task<string> FetchAsync(CatalogApp app, CancellationToken cancellationToken = default) =>
            throw new ApkVerificationException("none");
    }
}
