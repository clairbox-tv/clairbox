using System.Globalization;

namespace Clairbox.Core.Localization;

/// <summary>One language the app and the catalog are offered in.</summary>
/// <param name="Code">Catalog key and culture name, for example <c>zh-Hans</c>.</param>
/// <param name="NativeName">The language written in itself, shown in the language picker.</param>
public sealed record AppLanguage(string Code, string NativeName, bool IsRightToLeft)
{
    public CultureInfo Culture => CultureInfo.GetCultureInfo(Code);
}

/// <summary>The supported languages and the rules that map a Windows culture onto one of them.</summary>
public static class AppLanguages
{
    public const string English = "en";

    public static readonly IReadOnlyList<AppLanguage> All =
    [
        new("en", "English", false),
        new("fr", "Français", false),
        new("es", "Español", false),
        new("de", "Deutsch", false),
        new("ar", "العربية", true),
        new("zh-Hans", "简体中文", false),
        new("pt-BR", "Português (Brasil)", false),
        new("ru", "Русский", false),
    ];

    public static bool IsSupported(string? code) => Canonical(code) is not null;

    /// <summary>The supported language's canonical code, or null when the code is not supported.</summary>
    public static string? Canonical(string? code) =>
        All.FirstOrDefault(language => string.Equals(language.Code, code, StringComparison.OrdinalIgnoreCase))?.Code;

    public static AppLanguage Get(string? code) =>
        All.FirstOrDefault(language => string.Equals(language.Code, code, StringComparison.OrdinalIgnoreCase)) ?? All[0];

    /// <summary>
    /// The supported language of a culture, or null. Simplified Chinese (zh-Hans, zh-CN, zh-SG) only; every Portuguese
    /// culture takes pt-BR.
    /// </summary>
    public static string? CodeFor(CultureInfo culture)
    {
        var name = culture.Name;
        switch (culture.TwoLetterISOLanguageName)
        {
            case "zh":
                var simplified = name.StartsWith("zh-Hans", StringComparison.OrdinalIgnoreCase)
                                 || string.Equals(name, "zh-CN", StringComparison.OrdinalIgnoreCase)
                                 || string.Equals(name, "zh-SG", StringComparison.OrdinalIgnoreCase);
                return simplified ? "zh-Hans" : null;
            case "pt":
                return "pt-BR";
            default:
                return Canonical(culture.TwoLetterISOLanguageName);
        }
    }

    /// <summary>The language to preselect for a Windows culture: its own if supported, otherwise English.</summary>
    public static AppLanguage Preselect(CultureInfo systemCulture) => Get(CodeFor(systemCulture));

    public static bool IsRightToLeft(CultureInfo culture) => CodeFor(culture) is { } code && Get(code).IsRightToLeft;
}
