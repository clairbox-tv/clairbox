using System.Globalization;
using System.Text.Json;
using Clairbox.Core.Catalog;
using Clairbox.Core.Localization;
using Clairbox.Core.Settings;

namespace Clairbox.Core.Tests;

public sealed class LocalizationTests
{
    private const string Json = """{"en":"Hello","fr":"Bonjour","ar":"مرحبا","zh-Hans":"你好","pt-BR":"Olá","ru":"Привет"}""";

    private static LocalizedText Parse(string json) =>
        JsonSerializer.Deserialize<LocalizedText>(json, CatalogLoader.JsonOptions)!;

    [Theory]
    [InlineData("en-US", "Hello")]
    [InlineData("fr-CA", "Bonjour")]
    [InlineData("ar-EG", "مرحبا")]
    [InlineData("zh-Hans", "你好")]
    [InlineData("zh-CN", "你好")]
    [InlineData("zh-SG", "你好")]
    [InlineData("pt-PT", "Olá")]
    [InlineData("pt-BR", "Olá")]
    [InlineData("ru-RU", "Привет")]
    [InlineData("zh-TW", "Hello")]
    [InlineData("es-ES", "Hello")]
    [InlineData("de-DE", "Hello")]
    [InlineData("ja-JP", "Hello")]
    public void ForPicksTheLanguageOrFallsBackToEnglish(string culture, string expected)
    {
        Assert.Equal(expected, Parse(Json).For(CultureInfo.GetCultureInfo(culture)));
    }

    [Fact]
    public void ExistingTwoLanguageJsonStillReads()
    {
        var text = Parse("""{"en":"A","fr":"B"}""");

        Assert.Equal("A", text.En);
        Assert.Equal("B", text.Fr);
        Assert.Equal("B", text.For(CultureInfo.GetCultureInfo("fr")));
    }

    [Fact]
    public void EmptyTranslationFallsBackToEnglish()
    {
        Assert.Equal("A", Parse("""{"en":"A","ru":""}""").For(CultureInfo.GetCultureInfo("ru")));
    }

    [Fact]
    public void WritingKeepsEveryLanguageInOrder()
    {
        var json = JsonSerializer.Serialize(Parse(Json), CatalogLoader.JsonOptions);

        Assert.Equal(Parse(Json).Texts, Parse(json).Texts);
        Assert.True(json.IndexOf("\"en\"", StringComparison.Ordinal) < json.IndexOf("\"fr\"", StringComparison.Ordinal));
    }

    [Fact]
    public void NonObjectOrRepeatedKeyIsRejected()
    {
        Assert.Throws<JsonException>(() => Parse("\"text\""));
        Assert.Throws<JsonException>(() => Parse("""{"en":"A","EN":"B"}"""));
        Assert.Throws<JsonException>(() => Parse("""{"en":1}"""));
    }

    [Theory]
    [InlineData("fr-FR", "fr")]
    [InlineData("zh-CN", "zh-Hans")]
    [InlineData("zh-Hant-TW", "en")]
    [InlineData("pt-PT", "pt-BR")]
    [InlineData("ru-RU", "ru")]
    [InlineData("ar-SA", "ar")]
    [InlineData("it-IT", "en")]
    public void PreselectFollowsTheWindowsLanguage(string culture, string expected)
    {
        Assert.Equal(expected, AppLanguages.Preselect(CultureInfo.GetCultureInfo(culture)).Code);
    }

    [Fact]
    public void OnlyArabicIsRightToLeft()
    {
        Assert.Equal(["ar"], AppLanguages.All.Where(language => language.IsRightToLeft).Select(language => language.Code));
        Assert.True(AppLanguages.IsRightToLeft(CultureInfo.GetCultureInfo("ar-MA")));
        Assert.False(AppLanguages.IsRightToLeft(CultureInfo.GetCultureInfo("fr")));
    }

    [Fact]
    public void EveryLanguageHasACulture()
    {
        Assert.Equal(8, AppLanguages.All.Count);
        foreach (var language in AppLanguages.All)
        {
            Assert.Equal(language.Code, language.Culture.Name, ignoreCase: true);
        }
    }

    [Fact]
    public void SettingsRoundTripAndTolerateBadFiles()
    {
        var directory = Path.Combine(Path.GetTempPath(), "clairbox-settings-" + Guid.NewGuid().ToString("N"));
        try
        {
            var store = new SettingsStore(Path.Combine(directory, "settings.json"));
            Assert.Null(store.LoadLanguage());

            Assert.True(store.SaveLanguage("zh-hans"));
            Assert.Equal("zh-Hans", store.LoadLanguage());
            Assert.Contains("\"language\"", File.ReadAllText(store.FilePath), StringComparison.Ordinal);
            Assert.False(store.SaveLanguage("xx"));

            File.WriteAllText(store.FilePath, "not json");
            Assert.Null(store.LoadLanguage());
            File.WriteAllText(store.FilePath, """{"language":"hi"}""");
            Assert.Null(store.LoadLanguage());
        }
        finally
        {
            if (Directory.Exists(directory))
            {
                Directory.Delete(directory, recursive: true);
            }
        }
    }
}
