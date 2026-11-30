using Clairbox.Core.Adb;
using Clairbox.Core.Catalog;
using Clairbox.Core.Recipes;

namespace Clairbox.Core.Setup;

/// <summary>
/// The private DNS the user types instead of picking one from the catalog. It is a recipe built at run time with the
/// very same steps as the catalog's DNS recipes (<see cref="PrivateDnsSteps"/>), so the engine, the journal, the undo
/// and the Internet check behave identically. It is never written into the catalog.
/// </summary>
public static class CustomPrivateDns
{
    /// <summary>The id of this recipe in the choices, the plan and the journal. No catalog recipe may use it.</summary>
    public const string RecipeId = "dns-custom";

    /// <summary>The recipe for a validated host name; its title and description are the host name itself.</summary>
    public static CatalogRecipe Recipe(ShellToken host) =>
        new(RecipeId, new LocalizedText(host.Value, host.Value), new LocalizedText(host.Value, host.Value), PrivateDnsSteps.For(host));
}

/// <summary>The steps of every private DNS: set the host name, set the mode, then check the Internet.</summary>
public static class PrivateDnsSteps
{
    public static IReadOnlyList<RecipeStep> For(ShellToken host) =>
    [
        new SetSettingStep("global", "private_dns_specifier", host.Value),
        new SetSettingStep("global", "private_dns_mode", "hostname"),
        new CheckInternetStep(),
    ];
}
