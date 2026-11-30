using Clairbox.Core.Apks;
using Clairbox.Core.Catalog;
using Clairbox.Core.Devices;
using Clairbox.Core.Recipes;
using Clairbox.Core.Setup;
using Clairbox.Core.Tests.Fakes;

namespace Clairbox.Core.Tests;

/// <summary>NovaUI and Projectivy as home screens: install, then open the app on the TV; previews and info links.</summary>
public sealed class HomeAppTests
{
    private const string Device = "abc123";
    private const string Leanback = "android.intent.category.LEANBACK_LAUNCHER";
    private static readonly DateTimeOffset Now = new(2026, 11, 29, 12, 0, 0, TimeSpan.Zero);

    private readonly FakeBox _box = new();
    private readonly MemoryJournalStore _journal = new();
    private readonly FakeApks _apks = new();

    private RecipeEngine Engine => new(_box, _journal, _apks);

    private static DeviceProfile Box(DeviceFamily family = DeviceFamily.AndroidTv) =>
        new("10.0.0.2:5555", "Xiaomi", "MIBOX3", "9", 28, family, null, 4L << 30, null, new HashSet<SuspicionSignal>(), "once");

    private static CatalogDocument Starter()
    {
        var dir = new DirectoryInfo(AppContext.BaseDirectory);
        while (!File.Exists(Path.Combine(dir!.FullName, "Clairbox.sln")))
        {
            dir = dir.Parent;
        }

        return CatalogLoader.Load(File.ReadAllBytes(Path.Combine(dir.FullName, "catalog", "catalog.json")), null, null, true, 0, Now).Document;
    }

    [Fact]
    public void CatalogHasNovaUiAsAnApkHomeThatIsOurs()
    {
        var catalog = Starter();
        var app = catalog.FindApp("novaui")!;

        Assert.Equal("tv.novafast.ui", app.Package);
        Assert.Equal(InstallMethods.Apk, app.Install.Method);
        Assert.Equal("https://novafast.tv/download/novaui-0.3.0.apk", app.Install.Url!.AbsoluteUri);
        Assert.Equal("d93fa6b548087de01b4a64a3818e479114eac527048b0893ee63d0460fdf1880", app.Install.Sha256);
        Assert.Equal(1964472, app.Install.Size);
        Assert.True(app.Ours);
        Assert.Null(app.Card);
        Assert.DoesNotContain(catalog.Players, player => player.Id == "novaui");
        Assert.Equal(["home-novaui", "home-projectivy"], catalog.HomeRecipes.Select(recipe => recipe.Id));
        Assert.Same(app, catalog.AppOf(catalog.FindRecipe("home-novaui")!));
        Assert.Empty(CatalogValidator.Validate(catalog));
        Assert.True(catalog.Version >= 6);
        Assert.NotNull(catalog.FindRecipe("home-novaui")!.Title.Fr);
        Assert.NotNull(catalog.FindRecipe("home-novaui")!.Description.Fr);
    }

    [Fact]
    public void ProjectivyKeepsItsStorePageAndCarriesItsInfoUrl()
    {
        var catalog = Starter();

        Assert.Equal(InstallMethods.Store, catalog.FindApp("projectivy")!.Install.Method);
        Assert.Equal(
            "https://play.google.com/store/apps/details?id=com.spocky.projengmenu",
            catalog.FindApp("projectivy")!.InfoUrl!.AbsoluteUri);
        Assert.False(catalog.FindApp("projectivy")!.Ours);
    }

    [Theory]
    [InlineData("http://play.google.com/store/apps/details?id=x.y")]
    [InlineData("https://user:pw@play.google.com/store")]
    [InlineData("https://play.google.com:8443/store")]
    [InlineData("https://203.0.113.5/store")]
    [InlineData("https://play.google.com/store#frag")]
    [InlineData("ftp://play.google.com/store")]
    public void InfoUrlMustBeAPlainHttpsPage(string url)
    {
        var catalog = Starter();
        var app = catalog.FindApp("projectivy")!;
        var broken = catalog with { Apps = [.. catalog.Apps.Where(a => a.Id != app.Id), app with { InfoUrl = new Uri(url) }] };

        Assert.Contains(CatalogValidator.Validate(broken), error => error.Contains("infoUrl", StringComparison.Ordinal));
    }

    [Fact]
    public void InfoUrlSurvivesAJsonRoundTrip()
    {
        var json = System.Text.Json.JsonSerializer.Serialize(Starter(), CatalogLoader.JsonOptions);

        var back = CatalogLoader.Load(System.Text.Encoding.UTF8.GetBytes(json), null, null, true, 0, Now).Document;

        Assert.NotNull(back.FindApp("projectivy")!.InfoUrl);
        Assert.True(back.FindApp("novaui")!.Ours);
    }

    [Fact]
    public void OpenAppMustFollowTheInstallOfTheSameApp()
    {
        var catalog = Starter();
        var home = catalog.FindRecipe("home-novaui")!;
        var openFirst = home with { Steps = [new OpenAppStep("novaui"), new InstallAppStep("novaui")] };
        var otherApp = home with { Steps = [new InstallAppStep("novaui"), new OpenAppStep("projectivy")] };
        var unknown = home with { Steps = [new InstallAppStep("novaui"), new OpenAppStep("nope")] };

        foreach (var bad in new[] { openFirst, otherApp, unknown })
        {
            var broken = catalog with { Recipes = [.. catalog.Recipes.Where(r => r.Id != home.Id), bad] };
            Assert.NotEmpty(CatalogValidator.Validate(broken));
        }
    }

    [Fact]
    public void PlanForNovaUiIsDownloadThenOpen()
    {
        var plan = SetupPlanner.Plan(Starter(), Box(), new SetupChoices([], HomeRecipe: "home-novaui"));

        Assert.Equal([typeof(InstallAppStep), typeof(OpenAppStep)], plan.Steps.Select(step => step.Step.GetType()));
        Assert.All(plan.Steps, step => Assert.Equal("home-novaui", step.RecipeId));
        Assert.Equal("novaui", ((OpenAppStep)plan.Steps[1].Step).AppId);
    }

    [Fact]
    public void KeepingTheOriginalHomePlansNothing()
    {
        var plan = SetupPlanner.Plan(Starter(), Box(), new SetupChoices([]));

        Assert.True(plan.IsEmpty);
    }

    [Fact]
    public async Task NovaUiIsVerifiedInstalledJournaledThenOpenedWithoutForceStop()
    {
        var catalog = Starter();
        var app = catalog.FindApp("novaui")!;
        _box.ApkPackages[FakeApks.PathFor(app)] = app.Package;
        var plan = SetupPlanner.Plan(catalog, Box(), new SetupChoices([], HomeRecipe: "home-novaui"));

        var results = new List<StepResult>();
        foreach (var planned in plan.Steps)
        {
            results.Add(await Engine.ApplyStepAsync(Box(), Device, catalog, planned.RecipeId, planned.Step));
        }

        var open = $"monkey -p tv.novafast.ui -c {Leanback} 1";
        Assert.Equal([StepOutcome.Applied, StepOutcome.Applied], results.Select(r => r.Outcome));
        Assert.Equal([app.Id], _apks.Fetched);
        Assert.Contains(open, _box.Commands);
        Assert.True(_box.Commands.IndexOf("install novaui.apk") < _box.Commands.IndexOf(open));
        Assert.DoesNotContain(_box.Commands, command => command.Contains("force-stop", StringComparison.Ordinal));
        Assert.DoesNotContain(_box.Commands, command => command.Contains("accessibility", StringComparison.Ordinal));

        // Opening changes nothing: the journal only holds the install, and undoing removes the app.
        var entry = Assert.Single(Engine.ActiveChanges(Device));
        Assert.IsType<UninstallPackageUndo>(entry.Undo);
        await Engine.RollbackAsync(Box().Serial, Device);
        Assert.DoesNotContain(app.Package, _box.Installed);
    }

    [Fact]
    public async Task StoreHomeIsOpenedAfterTheUserConfirmedTheInstall()
    {
        var catalog = Starter();
        var projectivy = catalog.FindApp("projectivy")!;
        var steps = catalog.FindRecipe("home-projectivy")!.Steps;

        var install = await Engine.ApplyStepAsync(Box(), Device, catalog, "home-projectivy", steps[0]);
        Assert.Equal(StepOutcome.WaitingForUser, install.Outcome);

        // Still not installed (the user has not finished): nothing is opened.
        var early = await Engine.ApplyStepAsync(Box(), Device, catalog, "home-projectivy", steps[1]);
        Assert.Equal(StepOutcome.Skipped, early.Outcome);
        Assert.DoesNotContain(_box.Commands, command => command.StartsWith("monkey", StringComparison.Ordinal));

        _box.Installed.Add(projectivy.Package);
        Assert.True(await Engine.ConfirmStoreInstallAsync(Box(), Device, "home-projectivy", projectivy));
        var opened = await Engine.ApplyStepAsync(Box(), Device, catalog, "home-projectivy", steps[1]);

        Assert.Equal(StepOutcome.Applied, opened.Outcome);
        Assert.Contains($"monkey -p com.spocky.projengmenu -c {Leanback} 1", _box.Commands);
        Assert.DoesNotContain(_box.Commands, command => command.Contains("force-stop", StringComparison.Ordinal));
    }

    [Fact]
    public async Task AppWithOnlyAPhoneLauncherIsOpenedWithTheLauncherCategory()
    {
        var catalog = Starter();
        _box.Installed.Add("tv.novafast.ui");
        _box.NoLeanbackLauncher.Add("tv.novafast.ui");

        var result = await Engine.ApplyStepAsync(Box(), Device, catalog, "home-novaui", new OpenAppStep("novaui"));

        Assert.Equal(StepOutcome.Applied, result.Outcome);
        Assert.Contains("monkey -p tv.novafast.ui -c android.intent.category.LAUNCHER 1", _box.Commands);
    }

    [Fact]
    public async Task AppThatCannotBeOpenedDoesNotStopTheRun()
    {
        var catalog = Starter();
        _box.Installed.Add("tv.novafast.ui");
        _box.FailOn = "monkey";

        var result = await Engine.ApplyStepAsync(Box(), Device, catalog, "home-novaui", new OpenAppStep("novaui"));

        Assert.Equal(StepOutcome.Skipped, result.Outcome);
        Assert.Equal(StepFailure.Refused, result.Failure);
        Assert.Empty(Engine.ActiveChanges(Device));
    }

    [Fact]
    public void EveryHomeRecipeOnlyInstallsThenOpensItsApp()
    {
        var catalog = Starter();

        foreach (var home in catalog.HomeRecipes)
        {
            Assert.Collection(
                home.Steps,
                step => Assert.IsType<InstallAppStep>(step),
                step => Assert.Equal(((InstallAppStep)home.Steps[0]).AppId, Assert.IsType<OpenAppStep>(step).AppId));
        }
    }

    private sealed class FakeApks : IApkSource
    {
        public List<string> Fetched { get; } = [];

        public static string PathFor(CatalogApp app) => $"/cache/{app.Id}.apk";

        public Task<string> FetchAsync(CatalogApp app, CancellationToken cancellationToken = default)
        {
            Fetched.Add(app.Id);
            return Task.FromResult(PathFor(app));
        }
    }
}
