using System.Text;
using Clairbox.Core.Catalog;
using Clairbox.Core.Devices;
using Clairbox.Core.Recipes;
using Clairbox.Core.Setup;

namespace Clairbox.Core.Tests;

public sealed class SetupPlannerTests
{
    private static readonly DateTimeOffset Now = new(2026, 11, 27, 12, 0, 0, TimeSpan.Zero);

    private static CatalogDocument Starter()
    {
        var dir = new DirectoryInfo(AppContext.BaseDirectory);
        while (!File.Exists(Path.Combine(dir!.FullName, "Clairbox.sln")))
        {
            dir = dir.Parent;
        }

        var json = File.ReadAllBytes(Path.Combine(dir.FullName, "catalog", "catalog.json"));
        return CatalogLoader.Load(json, null, null, true, 0, Now).Document;
    }

    private static DeviceProfile Box(DeviceFamily family = DeviceFamily.GoogleTv, long? free = 4L << 30, params SuspicionSignal[] signals) =>
        new("10.0.0.2:5555", "X", "Y", "12", 31, family, null, free, null, new HashSet<SuspicionSignal>(signals));

    [Fact]
    public void OurPlayerComesFirstWithAtLeastThreeOthers()
    {
        var players = Starter().Players;

        Assert.True(players[0].Card!.Ours);
        Assert.True(players.Count >= 4);
        Assert.Single(players, player => player.Card!.Ours);
    }

    [Fact]
    public void PackAndPlayerAreMergedWithoutDuplicates()
    {
        var catalog = Starter();

        var plan = SetupPlanner.Plan(catalog, Box(), catalog.AllPacks[0].Recipes, "vlc");

        var apps = plan.Steps.Select(step => ((InstallAppStep)step.Step).AppId).ToList();
        Assert.Equal(["vlc", "xplore"], apps);
        Assert.Empty(plan.Warnings);
    }

    [Fact]
    public void PlayerStepUsesThePlayerRecipeId()
    {
        var plan = SetupPlanner.Plan(Starter(), Box(), [], "kodi");

        Assert.Equal(SetupPlanner.PlayerRecipeId, Assert.Single(plan.Steps).RecipeId);
    }

    [Fact]
    public void NoPlayerAndNoPackGivesAnEmptyPlan()
    {
        Assert.True(SetupPlanner.Plan(Starter(), Box(), [], null).IsEmpty);
    }

    [Fact]
    public void FireTvOnlyGetsAppsFromTheAmazonAppstore()
    {
        var catalog = Starter();

        var plan = SetupPlanner.Plan(catalog, Box(DeviceFamily.FireOs), catalog.AllPacks[0].Recipes, "tivimate");

        Assert.DoesNotContain(plan.Steps, step => step.Step is InstallAppStep { AppId: "tivimate" });
        Assert.Contains(PlanWarning.StepsLeftOut, plan.Warnings);
        Assert.Equal(Availability.NotInThisStore, StoreAvailability.For(catalog.FindApp("tivimate")!, Box(DeviceFamily.FireOs)));
        Assert.Equal(Availability.Available, StoreAvailability.For(catalog.FindApp("vlc")!, Box(DeviceFamily.FireOs)));
    }

    [Fact]
    public void BoxWithoutPlayStoreCannotUseStoreInstalls()
    {
        var box = Box(DeviceFamily.AndroidTv, 4L << 30, SuspicionSignal.NoPlayStore);

        Assert.Equal(Availability.NoStoreOnBox, StoreAvailability.For(Starter().FindApp("vlc")!, box));
        Assert.True(SetupPlanner.Plan(Starter(), box, [], "vlc").IsEmpty);
    }

    [Fact]
    public void LowStorageIsWarned()
    {
        var plan = SetupPlanner.Plan(Starter(), Box(free: 100L * 1024 * 1024), [], "vlc");

        Assert.Contains(PlanWarning.LowStorage, plan.Warnings);
    }

    [Fact]
    public void PrivateDnsStepsAreLeftOutWhereUnsupported()
    {
        var catalog = Starter() with
        {
            Recipes =
            [
                new CatalogRecipe(
                    "dns",
                    new LocalizedText("DNS", "DNS"),
                    new LocalizedText("d", "d"),
                    [new SetSettingStep("global", "private_dns_mode", "hostname")]),
            ],
        };

        var plan = SetupPlanner.Plan(catalog, Box(DeviceFamily.FireOs), ["dns"], null);

        Assert.True(plan.IsEmpty);
        Assert.Contains(PlanWarning.StepsLeftOut, plan.Warnings);
    }

    [Theory]
    [InlineData("\"ours\": true,", "")] // no "ours" first: fine as long as nobody is ours
    public void CatalogWithoutOurPlayerIsValid(string from, string to)
    {
        var text = File.ReadAllText(Path.Combine(RootOf(), "catalog", "catalog.json")).Replace(from, to, StringComparison.Ordinal);

        CatalogLoader.Load(Encoding.UTF8.GetBytes(text), null, null, true, 0, Now);
    }

    [Fact]
    public void OurPlayerMustComeFirstAndNotAlone()
    {
        var catalog = Starter();
        var players = catalog.Players;
        var reordered = catalog with { Apps = [.. players.Skip(1), players[0]] };
        var alone = catalog with
        {
            Apps = [players[0], catalog.FindApp("vlc")! with { Card = null }, catalog.FindApp("xplore")!],
        };

        Assert.Empty(CatalogValidator.Validate(catalog));

        Assert.NotEmpty(CatalogValidator.Validate(reordered));
        Assert.NotEmpty(CatalogValidator.Validate(alone));
    }

    [Fact]
    public void UnknownCriterionOrMissingStoresAreRefused()
    {
        var catalog = Starter();
        var vlc = catalog.FindApp("vlc")!;
        var badCard = catalog with { Apps = [.. catalog.Apps.Where(a => a.Id != "vlc"), vlc with { Card = vlc.Card! with { Features = ["best-player"] } }] };
        var noStores = catalog with { Apps = [.. catalog.Apps.Where(a => a.Id != "vlc"), vlc with { Install = new AppInstall(InstallMethods.Store) }] };

        Assert.NotEmpty(CatalogValidator.Validate(badCard));
        Assert.NotEmpty(CatalogValidator.Validate(noStores));
    }

    [Fact]
    public void PackWithUnknownRecipeIsRefused()
    {
        var catalog = Starter();
        var bad = catalog with { Packs = [catalog.AllPacks[0] with { Recipes = ["nope"] }] };

        Assert.NotEmpty(CatalogValidator.Validate(bad));
    }

    private static string RootOf()
    {
        var dir = new DirectoryInfo(AppContext.BaseDirectory);
        while (!File.Exists(Path.Combine(dir!.FullName, "Clairbox.sln")))
        {
            dir = dir.Parent;
        }

        return dir.FullName;
    }
}
