using System.Text.RegularExpressions;
using Clairbox.Core.Adb;
using Clairbox.Core.Localization;
using Clairbox.Core.Recipes;
using Clairbox.Core.Setup;

namespace Clairbox.Core.Catalog;

/// <summary>
/// Content rules of the catalog, enforced by code and not only by documentation: no field can carry a playlist,
/// server, portal, EPG or add-on address; APKs come from HTTPS and are pinned by SHA-256; recipes only use the
/// allowed actions on unprotected packages and allowed settings.
/// </summary>
public static partial class CatalogValidator
{
    public static IReadOnlyList<string> Validate(CatalogDocument catalog)
    {
        var errors = new List<string>();
        if (catalog.SchemaVersion != CatalogDocument.CurrentSchema)
        {
            errors.Add($"Unsupported schema {catalog.SchemaVersion}.");
        }

        if (catalog.Version <= 0)
        {
            errors.Add("Version must be positive.");
        }

        var ids = new HashSet<string>(StringComparer.Ordinal);
        foreach (var app in catalog.Apps ?? [])
        {
            ValidateApp(app, ids, errors);
        }

        var recipeIds = new HashSet<string>(StringComparer.Ordinal);
        foreach (var recipe in catalog.Recipes ?? [])
        {
            if (!Id().IsMatch(recipe.Id ?? string.Empty) || !recipeIds.Add(recipe.Id!))
            {
                errors.Add($"Recipe id '{recipe.Id}' is invalid or duplicated.");
            }

            if (recipe.Id == CustomPrivateDns.RecipeId)
            {
                errors.Add($"Recipe id '{recipe.Id}' is reserved for the custom private DNS.");
            }

            if (string.IsNullOrWhiteSpace(recipe.Title?.En) || string.IsNullOrWhiteSpace(recipe.Title?.Fr))
            {
                errors.Add($"Recipe '{recipe.Id}' needs an English and a French title.");
            }

            CheckLanguages(recipe.Title, $"Recipe '{recipe.Id}' title", errors);
            CheckLanguages(recipe.Description, $"Recipe '{recipe.Id}' description", errors);

            if (recipe.Steps is null || recipe.Steps.Count == 0)
            {
                errors.Add($"Recipe '{recipe.Id}' has no steps.");
                continue;
            }

            foreach (var step in recipe.Steps)
            {
                ValidateStep(recipe, step, catalog, errors);
            }

            if (recipe.Match is not null)
            {
                ValidateModelRecipe(recipe, errors);
            }
        }

        ValidateRoles(catalog, errors);

        var packIds = new HashSet<string>(StringComparer.Ordinal);
        foreach (var pack in catalog.AllPacks)
        {
            if (!Id().IsMatch(pack.Id ?? string.Empty) || !packIds.Add(pack.Id!))
            {
                errors.Add($"Pack id '{pack.Id}' is invalid or duplicated.");
            }

            if (string.IsNullOrWhiteSpace(pack.Title?.En) || string.IsNullOrWhiteSpace(pack.Title?.Fr))
            {
                errors.Add($"Pack '{pack.Id}' needs an English and a French title.");
            }

            CheckLanguages(pack.Title, $"Pack '{pack.Id}' title", errors);
            CheckLanguages(pack.Description, $"Pack '{pack.Id}' description", errors);

            foreach (var recipeId in pack.Recipes ?? [])
            {
                if (!recipeIds.Contains(recipeId))
                {
                    errors.Add($"Pack '{pack.Id}': unknown recipe '{recipeId}'.");
                }
            }
        }

        ValidatePlayers(catalog, errors);
        return errors;
    }

    /// <summary>Every language key must be a supported language and its text must not be blank.</summary>
    private static void CheckLanguages(LocalizedText? text, string what, List<string> errors)
    {
        foreach (var (code, value) in text?.Texts ?? new Dictionary<string, string>())
        {
            if (!AppLanguages.IsSupported(code))
            {
                errors.Add($"{what} has an unsupported language '{code}'.");
            }
            else if (string.IsNullOrWhiteSpace(value))
            {
                errors.Add($"{what} has an empty '{code}' text.");
            }
        }
    }

    private static void ValidateModelRecipe(CatalogRecipe recipe, List<string> errors)
    {
        var match = recipe.Match!;
        var keys = (match.Devices ?? []).Concat(match.Models ?? []).ToList();
        if (keys.Count == 0 || keys.Any(key => !ShellToken.IsSafe(key)))
        {
            errors.Add($"Model list '{recipe.Id}' needs safe device or model names.");
        }

        // A model list only turns off pre-installed apps, and never one that people use.
        foreach (var step in recipe.Steps)
        {
            if (step is not DisablePackageStep disable)
            {
                errors.Add($"Model list '{recipe.Id}' may only disable apps.");
            }
            else if (Safety.IsKeptByDefault(disable.Package))
            {
                errors.Add($"Model list '{recipe.Id}' disables '{disable.Package}', which is kept by default.");
            }
        }
    }

    private static void ValidateRoles(CatalogDocument catalog, List<string> errors)
    {
        foreach (var id in catalog.Homes ?? [])
        {
            var recipe = catalog.FindRecipe(id);
            if (recipe is null || recipe.Steps.Any(step => step is not (InstallAppStep or OpenAppStep)))
            {
                errors.Add($"Home '{id}' must be a recipe that only installs and opens apps.");
            }
        }

        foreach (var id in catalog.Dns ?? [])
        {
            var recipe = catalog.FindRecipe(id);
            var steps = recipe?.Steps ?? [];
            var settingsOnly = steps.Count >= 2
                && steps.Take(steps.Count - 1).All(step => step is SetSettingStep s && s.Key.StartsWith("private_dns", StringComparison.Ordinal))
                && steps[^1] is CheckInternetStep;
            if (!settingsOnly)
            {
                errors.Add($"DNS '{id}' must set private DNS, then check the Internet connection.");
            }
        }
    }

    private static void ValidatePlayers(CatalogDocument catalog, List<string> errors)
    {
        var players = catalog.Players;
        var ours = players.Count(app => app.Card!.Ours);
        if (ours > 1 || (ours == 1 && !players[0].Card!.Ours))
        {
            errors.Add("At most one player is ours, and it comes first.");
        }

        if (ours == 1 && players.Count < 4)
        {
            // Our app is never offered alone: at least three other players stand next to it.
            errors.Add("Our player needs at least three other players next to it.");
        }

        foreach (var app in players)
        {
            var card = app.Card!;
            if (string.IsNullOrWhiteSpace(card.Summary?.En) || string.IsNullOrWhiteSpace(card.Summary?.Fr))
            {
                errors.Add($"Player '{app.Id}' needs an English and a French summary.");
            }

            CheckLanguages(card.Summary, $"Player '{app.Id}' summary", errors);

            if (card.Features is null || card.Features.Any(feature => !PlayerFeatures.All.Contains(feature)) ||
                card.Features.Distinct(StringComparer.Ordinal).Count() != card.Features.Count)
            {
                errors.Add($"Player '{app.Id}' has unknown or repeated criteria.");
            }

            if (!DateOnly.TryParseExact(card.CheckedOn, "yyyy-MM-dd", System.Globalization.CultureInfo.InvariantCulture, System.Globalization.DateTimeStyles.None, out _))
            {
                errors.Add($"Player '{app.Id}' needs the date its criteria were checked (yyyy-MM-dd).");
            }
        }
    }

    private static void ValidateApp(CatalogApp app, HashSet<string> ids, List<string> errors)
    {
        if (!Id().IsMatch(app.Id ?? string.Empty) || !ids.Add(app.Id!))
        {
            errors.Add($"App id '{app.Id}' is invalid or duplicated.");
        }

        if (string.IsNullOrWhiteSpace(app.Name) || string.IsNullOrWhiteSpace(app.Publisher))
        {
            errors.Add($"App '{app.Id}' needs a name and an identifiable publisher.");
        }

        if (!IsPackageName(app.Package))
        {
            errors.Add($"App '{app.Id}' has an invalid package name.");
        }

        if (app.InfoUrl is { } info
            && (info.Scheme != Uri.UriSchemeHttps || !string.IsNullOrEmpty(info.UserInfo) || !string.IsNullOrEmpty(info.Fragment)
                || info.HostNameType != UriHostNameType.Dns || !info.IsDefaultPort))
        {
            errors.Add($"App '{app.Id}': infoUrl must be a plain https page on a host name.");
        }

        switch (app.Install?.Method)
        {
            case InstallMethods.Store:
                if (app.Install.Url is not null || app.Install.Sha256 is not null)
                {
                    errors.Add($"App '{app.Id}': a store install has no URL nor hash.");
                }

                if (app.Install.Stores is null || app.Install.Stores.Count == 0
                    || app.Install.Stores.Any(store => !Stores.All.Contains(store)))
                {
                    errors.Add($"App '{app.Id}': a store install lists its official stores (play, amazon).");
                }

                break;
            case InstallMethods.Apk:
                if (app.Install.Stores is not null)
                {
                    errors.Add($"App '{app.Id}': an APK install has no store list.");
                }

                var url = app.Install.Url;
                if (url is null
                    || url.Scheme != Uri.UriSchemeHttps
                    || !string.IsNullOrEmpty(url.Query)
                    || !string.IsNullOrEmpty(url.UserInfo)
                    || !url.AbsolutePath.EndsWith(".apk", StringComparison.OrdinalIgnoreCase))
                {
                    errors.Add($"App '{app.Id}': an APK must be an https URL ending in .apk, without query.");
                }

                if (app.Install.Sha256 is null || !Sha256().IsMatch(app.Install.Sha256))
                {
                    errors.Add($"App '{app.Id}': an APK needs its SHA-256 (64 lowercase hex).");
                }

                if (app.Install.Size is null or <= 0 or > 500L * 1024 * 1024)
                {
                    errors.Add($"App '{app.Id}': an APK needs its size (at most 500 MB).");
                }

                break;
            default:
                errors.Add($"App '{app.Id}': unknown install method '{app.Install?.Method}'.");
                break;
        }
    }

    private static void ValidateStep(CatalogRecipe recipe, RecipeStep step, CatalogDocument catalog, List<string> errors)
    {
        var recipeId = recipe.Id;
        switch (step)
        {
            case DisablePackageStep disable:
                if (!IsPackageName(disable.Package) || Safety.IsProtected(disable.Package))
                {
                    errors.Add($"Recipe '{recipeId}': package '{disable.Package}' cannot be disabled.");
                }

                break;
            case SetSettingStep setting:
                if (!Safety.IsAllowedSetting(setting.Namespace, setting.Key) || !ShellToken.IsSafe(setting.Value))
                {
                    errors.Add($"Recipe '{recipeId}': setting '{setting.Namespace}/{setting.Key}' is not allowed.");
                }

                break;
            case InstallAppStep install:
                if (catalog.FindApp(install.AppId) is null)
                {
                    errors.Add($"Recipe '{recipeId}': unknown app '{install.AppId}'.");
                }

                break;
            case OpenAppStep open:
                // Only an app the same recipe installed first: opening is the follow-up of an install, never a way
                // to start something else.
                if (catalog.FindApp(open.AppId) is null
                    || !recipe.Steps.TakeWhile(other => !ReferenceEquals(other, step)).OfType<InstallAppStep>().Any(install => install.AppId == open.AppId))
                {
                    errors.Add($"Recipe '{recipeId}': open-app '{open.AppId}' must follow the install of the same app.");
                }

                break;
            case CheckInternetStep:
                break;
            default:
                errors.Add($"Recipe '{recipeId}': unknown step.");
                break;
        }
    }

    public static bool IsPackageName(string? value) => value is not null && PackageName().IsMatch(value);

    [GeneratedRegex(@"^[a-z0-9][a-z0-9-]{0,63}\z")]
    private static partial Regex Id();

    [GeneratedRegex(@"^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+\z")]
    private static partial Regex PackageName();

    [GeneratedRegex(@"^[0-9a-f]{64}\z")]
    private static partial Regex Sha256();
}
