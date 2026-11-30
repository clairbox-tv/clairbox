using Clairbox.Core.Catalog;
using Clairbox.Core.Devices;
using Clairbox.Core.Recipes;

namespace Clairbox.Core.Setup;

/// <summary>One step of the plan, with the recipe it comes from (kept in the journal).</summary>
public sealed record PlannedStep(string RecipeId, RecipeStep Step);

public enum PlanWarning
{
    /// <summary>Less than 500 MB free: installs may fail.</summary>
    LowStorage,

    /// <summary>Some steps were left out because they do not apply to this box.</summary>
    StepsLeftOut,

    /// <summary>"Fewer ads" was chosen, but no tested list exists for this model yet.</summary>
    NoModelList,
}

/// <summary>What the user chose in the wizard.</summary>
/// <param name="Recipes">The recipes of the chosen pack, or the ones picked by hand.</param>
/// <param name="ModelList">Also apply the tested list for this model ("fewer ads").</param>
/// <param name="HomeRecipe">A new home screen, or null to keep the original one only.</param>
/// <param name="PlayerAppId">The chosen player, or null for "no player".</param>
/// <param name="DnsRecipe">A private DNS (a catalog recipe, or <see cref="CustomPrivateDns.RecipeId"/>), or null (the default).</param>
/// <param name="CustomDnsHost">The host name typed for the custom private DNS; only read when <paramref name="DnsRecipe"/> is the custom one.</param>
public sealed record SetupChoices(
    IReadOnlyList<string> Recipes,
    bool ModelList = false,
    string? HomeRecipe = null,
    string? PlayerAppId = null,
    string? DnsRecipe = null,
    string? CustomDnsHost = null);

public sealed record SetupPlan(IReadOnlyList<PlannedStep> Steps, IReadOnlySet<PlanWarning> Warnings, IReadOnlyList<CatalogRecipe> ModelLists)
{
    public bool IsEmpty => Steps.Count == 0;
}

/// <summary>
/// Turns the wizard's choices into an ordered list of steps: model list, apps, home screen, player, then the
/// private DNS last (its Internet check undoes it on failure).
/// </summary>
public static class SetupPlanner
{
    public const string PlayerRecipeId = "player";
    public const long LowStorageBytes = 500L * 1024 * 1024;

    public static SetupPlan Plan(CatalogDocument catalog, DeviceProfile device, IEnumerable<string> recipeIds, string? playerAppId) =>
        Plan(catalog, device, new SetupChoices(recipeIds.ToList(), PlayerAppId: playerAppId));

    public static SetupPlan Plan(CatalogDocument catalog, DeviceProfile device, SetupChoices choices)
    {
        var steps = new List<PlannedStep>();
        var warnings = new HashSet<PlanWarning>();
        var seen = new HashSet<string>(StringComparer.Ordinal);

        void Add(string recipeId, RecipeStep step)
        {
            if (!Applies(step, catalog, device))
            {
                warnings.Add(PlanWarning.StepsLeftOut);
            }
            else if (seen.Add(Key(recipeId, step)))
            {
                steps.Add(new PlannedStep(recipeId, step));
            }
        }

        var lists = choices.ModelList ? MatchingLists(catalog, device) : [];
        if (choices.ModelList && lists.Count == 0)
        {
            warnings.Add(PlanWarning.NoModelList);
        }

        if (lists.Count > 0)
        {
            // Several lists for the same box: only what they all agree on.
            var common = lists.Skip(1).Aggregate(
                Packages(lists[0]).ToHashSet(StringComparer.Ordinal),
                (set, list) => { set.IntersectWith(Packages(list)); return set; });
            foreach (var package in Packages(lists[0]).Where(common.Contains))
            {
                Add(lists[0].Id, new DisablePackageStep(package));
            }
        }

        var recipes = choices.Recipes.Concat(choices.HomeRecipe is null ? [] : [choices.HomeRecipe]);
        foreach (var recipe in recipes.Distinct(StringComparer.Ordinal).Select(catalog.FindRecipe).OfType<CatalogRecipe>())
        {
            foreach (var step in recipe.Steps)
            {
                Add(recipe.Id, step);
            }
        }

        if (choices.PlayerAppId is not null && catalog.FindApp(choices.PlayerAppId) is { Card: not null } player)
        {
            Add(PlayerRecipeId, new InstallAppStep(player.Id));
        }

        if (choices.DnsRecipe is not null && ResolveDnsRecipe(catalog, choices) is { } dns)
        {
            if (device.SupportsPrivateDns)
            {
                foreach (var step in dns.Steps)
                {
                    Add(dns.Id, step);
                }
            }
            else
            {
                warnings.Add(PlanWarning.StepsLeftOut);
            }
        }
        else if (choices.DnsRecipe is not null)
        {
            warnings.Add(PlanWarning.StepsLeftOut);
        }

        if (steps.Any(step => step.Step is InstallAppStep) && device.FreeStorageBytes is { } free && free < LowStorageBytes)
        {
            warnings.Add(PlanWarning.LowStorage);
        }

        return new SetupPlan(steps, warnings, lists);
    }

    /// <summary>
    /// The private DNS recipe the choices name: a catalog one, or the custom one built from the typed host name (null
    /// when the host name is not valid).
    /// </summary>
    public static CatalogRecipe? ResolveDnsRecipe(CatalogDocument catalog, SetupChoices choices)
    {
        if (choices.DnsRecipe is null)
        {
            return null;
        }

        return choices.DnsRecipe == CustomPrivateDns.RecipeId
            ? PrivateDnsHost.TryParse(choices.CustomDnsHost, out var host, out _) ? CustomPrivateDns.Recipe(host) : null
            : catalog.FindRecipe(choices.DnsRecipe);
    }

    /// <summary>The tested lists whose device or model name is this box's.</summary>
    public static IReadOnlyList<CatalogRecipe> MatchingLists(CatalogDocument catalog, DeviceProfile device) =>
        catalog.ModelRecipes.Where(recipe => recipe.Match!.Matches(device.Device, device.Model)).ToList();

    private static IEnumerable<string> Packages(CatalogRecipe recipe) =>
        recipe.Steps.OfType<DisablePackageStep>().Select(step => step.Package);

    private static bool Applies(RecipeStep step, CatalogDocument catalog, DeviceProfile device) => step switch
    {
        SetSettingStep setting when setting.Key.StartsWith("private_dns", StringComparison.Ordinal) => device.SupportsPrivateDns,
        InstallAppStep install => catalog.FindApp(install.AppId) is { } app
                                  && StoreAvailability.For(app, device) == Availability.Available,
        OpenAppStep open => catalog.FindApp(open.AppId) is { } app
                            && StoreAvailability.For(app, device) == Availability.Available,
        _ => true,
    };

    private static string Key(string recipeId, RecipeStep step) => step switch
    {
        DisablePackageStep disable => "disable:" + disable.Package,
        SetSettingStep setting => $"set:{setting.Namespace}/{setting.Key}",
        InstallAppStep install => "install:" + install.AppId,
        OpenAppStep open => "open:" + open.AppId,
        _ => $"{recipeId}:{step}",
    };
}
