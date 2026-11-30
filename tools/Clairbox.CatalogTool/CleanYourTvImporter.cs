using System.Text;
using System.Text.Json;
using System.Text.RegularExpressions;
using Clairbox.Core.Adb;
using Clairbox.Core.Catalog;
using Clairbox.Core.Recipes;

namespace Clairbox.CatalogTool;

/// <summary>
/// Reads CleanYourTV's <c>examples/&lt;model&gt;/debloat.txt</c> files (MIT) as data and turns each into a model list.
/// The list that keeps the original home and casting (<c>debloat-keep-cast.txt</c>) is preferred when it exists,
/// because Clairbox never replaces the original home. Protected packages and apps people use are left out here, and
/// the engine checks again on the box.
/// </summary>
internal static partial class CleanYourTvImporter
{
    private static readonly char[] KeySeparators = [',', ';'];

    /// <summary>Words that follow "model", "device" or "codename" in prose and are not names.</summary>
    private static readonly HashSet<string> NotKeys = new(StringComparer.OrdinalIgnoreCase)
    {
        "and", "as", "code", "here", "id", "in", "is", "label", "name", "number", "on", "says", "string", "with", "year",
        "the", "a", "an", "of", "for", "from", "same", "family", "only", "not", "this", "that", "list", "unit", "box", "tv",
    };

    public static List<CatalogRecipe> Import(string checkout, string commit, out string report)
    {
        var recipes = new List<CatalogRecipe>();
        int removedProtected = 0, removedKept = 0, skippedLists = 0;
        foreach (var folder in Directory.GetDirectories(Path.Combine(checkout, "examples")).Order(StringComparer.Ordinal))
        {
            var name = Path.GetFileName(folder);
            var file = File.Exists(Path.Combine(folder, "debloat-keep-cast.txt")) ? "debloat-keep-cast.txt" : "debloat.txt";
            var listPath = Path.Combine(folder, file);
            var tvPath = Path.Combine(folder, "tv.json");
            if (!File.Exists(listPath) || !File.Exists(tvPath))
            {
                continue;
            }

            using var tvJson = JsonDocument.Parse(File.ReadAllBytes(tvPath));
            var tv = tvJson.RootElement.TryGetProperty("tv", out var t) ? t.GetString() ?? name : name;
            var os = tvJson.RootElement.TryGetProperty("os", out var o) ? o.GetString() ?? string.Empty : string.Empty;
            var lines = File.ReadAllLines(listPath);

            var packages = new List<string>();
            foreach (var raw in lines)
            {
                var line = raw.Split('#')[0].Trim();
                if (line.Length == 0 || !CatalogValidator.IsPackageName(line) || packages.Contains(line))
                {
                    continue;
                }

                if (Safety.IsProtected(line))
                {
                    removedProtected++;
                }
                else if (Safety.IsKeptByDefault(line))
                {
                    removedKept++;
                }
                else
                {
                    packages.Add(line);
                }
            }

            var header = string.Join(' ', lines.TakeWhile(line => line.StartsWith('#')).Take(4));
            var (devices, models) = Keys(tv, header);
            if (packages.Count == 0 || devices.Count + models.Count == 0)
            {
                skippedLists++;
                continue;
            }

            var id = ("debloat-" + name).ToLowerInvariant();
            id = id.Length > 64 ? id[..64].TrimEnd('-') : id;
            recipes.Add(new CatalogRecipe(
                id,
                new LocalizedText(FewerAdsPrefix.Select(prefix => new KeyValuePair<string, string>(prefix.Key, prefix.Value + tv))),
                new LocalizedText(FewerAdsPrefix.Keys.Select(code => new KeyValuePair<string, string>(code, os))),
                packages.Select(package => (RecipeStep)new DisablePackageStep(package)).ToList(),
                new RecipeMatch(devices, models),
                $"cleanyourtv@{commit}:examples/{name}/{file}"));
        }

        report = $"Left out: {removedProtected} protected entries, {removedKept} apps kept by default, {skippedLists} lists without packages or names.";
        return recipes;
    }

    /// <summary>"Fewer ads: " in each app language, put before the TV name in the title of a model list.</summary>
    internal static readonly IReadOnlyDictionary<string, string> FewerAdsPrefix = new Dictionary<string, string>
    {
        ["en"] = "Fewer ads: ",
        ["fr"] = "Moins de pubs : ",
        ["es"] = "Menos anuncios: ",
        ["de"] = "Weniger Werbung: ",
        ["ar"] = "إعلانات أقل: ",
        ["zh-Hans"] = "少广告：",
        ["pt-BR"] = "Menos anúncios: ",
        ["ru"] = "Меньше рекламы: ",
    };

    /// <summary>Codenames and model names from "(MIBOX3, once)" in tv.json and "model X, codename Y" in the header.</summary>
    internal static (List<string> Devices, List<string> Models) Keys(string tv, string header)
    {
        var devices = new List<string>();
        var models = new List<string>();
        foreach (Match match in Labeled().Matches(header + " " + tv))
        {
            var list = match.Groups[1].Value.Equals("model", StringComparison.OrdinalIgnoreCase) ? models : devices;
            AddKey(list, match.Groups[2].Value);
        }

        foreach (Match group in Parentheses().Matches(tv))
        {
            foreach (var part in group.Groups[1].Value.Split(KeySeparators, StringSplitOptions.TrimEntries))
            {
                if (part.Contains(' ', StringComparison.Ordinal) || !LooksLikeKey(part))
                {
                    continue;
                }

                AddKey(devices, part);
                AddKey(models, part);
            }
        }

        return (devices, models);
    }

    /// <summary>Codenames are lower case ("once", "sif"); model names carry a digit ("MIBOX3") or start with AFT.</summary>
    private static bool LooksLikeKey(string part) =>
        ShellToken.IsSafe(part) && !part.All(char.IsAsciiDigit)
        && (part.Any(char.IsAsciiDigit) || part.All(c => !char.IsAsciiLetterUpper(c)) || part.StartsWith("AFT", StringComparison.Ordinal));

    private static void AddKey(List<string> list, string value)
    {
        var key = value.Trim().TrimEnd('.', ',', ';', ')');
        if (key.Length > 1 && LooksLikeKey(key) && !NotKeys.Contains(key) && !list.Contains(key, StringComparer.OrdinalIgnoreCase))
        {
            list.Add(key);
        }
    }

    [GeneratedRegex(@"\b(model|codename|device)\s+([A-Za-z0-9_.\-]+)", RegexOptions.IgnoreCase)]
    private static partial Regex Labeled();

    [GeneratedRegex(@"\(([^()]*)\)")]
    private static partial Regex Parentheses();
}
