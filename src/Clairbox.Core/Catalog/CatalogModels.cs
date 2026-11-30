using System.Globalization;
using System.Text.Json;
using System.Text.Json.Serialization;
using Clairbox.Core.Localization;
using Clairbox.Core.Recipes;

namespace Clairbox.Core.Catalog;

/// <summary>The signed catalog: the apps Clairbox may install and the recipes it may run.</summary>
public sealed record CatalogDocument(
    int SchemaVersion,
    int Version,
    DateTimeOffset Expires,
    IReadOnlyList<CatalogApp> Apps,
    IReadOnlyList<CatalogRecipe> Recipes,
    IReadOnlyList<CatalogPack>? Packs = null,
    IReadOnlyList<string>? Homes = null,
    IReadOnlyList<string>? Dns = null)
{
    public const int CurrentSchema = 1;

    public CatalogApp? FindApp(string id) => Apps.FirstOrDefault(app => app.Id == id);

    public CatalogRecipe? FindRecipe(string id) => Recipes.FirstOrDefault(recipe => recipe.Id == id);

    /// <summary>Video players shown as cards, in catalog order (our own app, if any, comes first).</summary>
    [JsonIgnore]
    public IReadOnlyList<CatalogApp> Players => Apps.Where(app => app.Card is not null).ToList();

    [JsonIgnore]
    public IReadOnlyList<CatalogPack> AllPacks => Packs ?? [];

    /// <summary>Recipes offered as a new home screen (one at most, the original home is always kept).</summary>
    [JsonIgnore]
    public IReadOnlyList<CatalogRecipe> HomeRecipes => (Homes ?? []).Select(FindRecipe).OfType<CatalogRecipe>().ToList();

    /// <summary>The app a recipe installs first (the one a home choice is about), if any.</summary>
    public CatalogApp? AppOf(CatalogRecipe recipe) =>
        recipe.Steps.OfType<InstallAppStep>().Select(step => FindApp(step.AppId)).FirstOrDefault(app => app is not null);

    /// <summary>Recipes offered as an optional private DNS (one at most, none by default).</summary>
    [JsonIgnore]
    public IReadOnlyList<CatalogRecipe> DnsRecipes => (Dns ?? []).Select(FindRecipe).OfType<CatalogRecipe>().ToList();

    /// <summary>Model lists: recipes that only apply to the boxes they match.</summary>
    [JsonIgnore]
    public IReadOnlyList<CatalogRecipe> ModelRecipes => Recipes.Where(recipe => recipe.Match is not null).ToList();

    /// <summary>Recipes that can be picked by hand: not a model list, a home screen or a DNS.</summary>
    [JsonIgnore]
    public IReadOnlyList<CatalogRecipe> PlainRecipes => Recipes
        .Where(recipe => recipe.Match is null
                         && !(Homes ?? []).Contains(recipe.Id, StringComparer.Ordinal)
                         && !(Dns ?? []).Contains(recipe.Id, StringComparer.Ordinal))
        .ToList();
}

/// <summary>
/// A text in several languages: a map from language code (en, fr, es, de, ar, zh-Hans, pt-BR, ru) to text.
/// English is the fallback.
/// </summary>
[JsonConverter(typeof(LocalizedTextConverter))]
public sealed class LocalizedText
{
    private readonly Dictionary<string, string> _texts;

    public LocalizedText(IEnumerable<KeyValuePair<string, string>> texts) =>
        _texts = new Dictionary<string, string>(texts, StringComparer.OrdinalIgnoreCase);

    public LocalizedText(string en, string fr)
        : this([new KeyValuePair<string, string>("en", en), new KeyValuePair<string, string>("fr", fr)])
    {
    }

    public IReadOnlyDictionary<string, string> Texts => _texts;

    public string? En => Get("en");

    public string? Fr => Get("fr");

    public string? Get(string code) => _texts.TryGetValue(code, out var text) ? text : null;

    /// <summary>The text in the culture's language, or English when this language has none.</summary>
    public string For(CultureInfo culture)
    {
        var code = AppLanguages.CodeFor(culture);
        if (code is not null && Get(code) is { Length: > 0 } text)
        {
            return text;
        }

        return En ?? string.Empty;
    }
}

/// <summary>Reads and writes <c>{"en": "...", "fr": "..."}</c> with any number of language keys.</summary>
public sealed class LocalizedTextConverter : JsonConverter<LocalizedText>
{
    public override LocalizedText Read(ref Utf8JsonReader reader, Type typeToConvert, JsonSerializerOptions options)
    {
        if (reader.TokenType != JsonTokenType.StartObject)
        {
            throw new JsonException("A localized text must be an object of language codes.");
        }

        var texts = new List<KeyValuePair<string, string>>();
        var seen = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        while (reader.Read() && reader.TokenType != JsonTokenType.EndObject)
        {
            var code = reader.GetString() ?? string.Empty;
            reader.Read();
            if (reader.TokenType != JsonTokenType.String || !seen.Add(code))
            {
                throw new JsonException($"Localized text '{code}' is not a string or is repeated.");
            }

            texts.Add(new(code, reader.GetString()!));
        }

        return new LocalizedText(texts);
    }

    public override void Write(Utf8JsonWriter writer, LocalizedText value, JsonSerializerOptions options)
    {
        writer.WriteStartObject();
        foreach (var language in AppLanguages.All)
        {
            if (value.Get(language.Code) is { } text)
            {
                writer.WriteString(language.Code, text);
            }
        }

        foreach (var (code, text) in value.Texts.Where(pair => !AppLanguages.IsSupported(pair.Key)))
        {
            writer.WriteString(code, text);
        }

        writer.WriteEndObject();
    }
}

/// <summary>How an app is installed.</summary>
public static class InstallMethods
{
    /// <summary>Open the app's page in the box's own store (Google Play or Amazon Appstore).</summary>
    public const string Store = "store";

    /// <summary>Download the publisher's official APK, check its pinned SHA-256, install it.</summary>
    public const string Apk = "apk";
}

/// <summary>Official stores a <c>store</c> install can use.</summary>
public static class Stores
{
    public const string GooglePlay = "play";
    public const string AmazonAppstore = "amazon";

    public static readonly IReadOnlySet<string> All = new HashSet<string>(StringComparer.Ordinal) { GooglePlay, AmazonAppstore };
}

/// <summary>
/// Where and how an app is installed. <c>Stores</c> is for store installs; <c>Url</c>, <c>Sha256</c> and
/// <c>Size</c> are for APKs only.
/// </summary>
public sealed record AppInstall(
    string Method,
    IReadOnlyList<string>? Stores = null,
    Uri? Url = null,
    string? Sha256 = null,
    long? Size = null);

/// <summary>
/// An app the catalog knows. Players have a <c>Card</c>. <c>InfoUrl</c> is an optional https page (the publisher's or
/// the store's) that Clairbox opens in the PC's browser to show screenshots; Clairbox itself fetches nothing from it.
/// <c>Ours</c> marks an app made by Clairbox's author when it has no player card (a home screen).
/// </summary>
public sealed record CatalogApp(
    string Id,
    string Name,
    string Publisher,
    string Package,
    AppInstall Install,
    PlayerCard? Card = null,
    Uri? InfoUrl = null,
    bool Ours = false);

/// <summary>
/// The card of a video player. Every card uses the same closed list of criteria; a criterion is listed only when the
/// publisher's official page states it, on the date given.
/// </summary>
public sealed record PlayerCard(LocalizedText Summary, IReadOnlyList<string> Features, string CheckedOn, bool Ours = false);

/// <summary>The criteria shown on every player card, in display order.</summary>
public static class PlayerFeatures
{
    public const string Free = "free";
    public const string PaidOptions = "paid-options";
    public const string TvGuide = "tv-guide";
    public const string AmazonAppstore = "amazon-appstore";
    public const string French = "french";
    public const string LgSamsung = "lg-samsung";
    public const string ResumeOnOtherDevice = "resume-other-device";
    public const string OnlineSubtitles = "online-subtitles";
    public const string NextEpisode = "next-episode";

    public static readonly IReadOnlyList<string> All =
    [
        Free, PaidOptions, TvGuide, AmazonAppstore, French, LgSamsung, ResumeOnOtherDevice, OnlineSubtitles, NextEpisode,
    ];
}

/// <summary>A ready-made set of recipes the user picks on the "pack" screen.</summary>
/// <remarks><c>ModelList</c>: the pack also takes the model list that matches the box ("fewer ads").</remarks>
public sealed record CatalogPack(
    string Id,
    LocalizedText Title,
    LocalizedText Description,
    IReadOnlyList<string> Recipes,
    bool ModelList = false);

/// <summary>A named list of steps shown to the user.</summary>
public sealed record CatalogRecipe(
    string Id,
    LocalizedText Title,
    LocalizedText Description,
    IReadOnlyList<RecipeStep> Steps,
    RecipeMatch? Match = null,
    string? Source = null);

/// <summary>
/// The boxes a model list applies to: its codenames (<c>ro.product.device</c>) or model names (<c>ro.product.model</c>),
/// compared without case.
/// </summary>
public sealed record RecipeMatch(IReadOnlyList<string> Devices, IReadOnlyList<string> Models)
{
    public bool Matches(string device, string model) =>
        (device.Length > 0 && Devices.Contains(device, StringComparer.OrdinalIgnoreCase))
        || (model.Length > 0 && Models.Contains(model, StringComparer.OrdinalIgnoreCase));
}
