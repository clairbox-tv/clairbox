using System.Text.Json;
using System.Text.Json.Serialization;
using Clairbox.Core.Localization;

namespace Clairbox.Core.Settings;

/// <summary>Per-user settings kept in <c>settings.json</c>. Today only the language.</summary>
public sealed record AppSettings([property: JsonPropertyName("language")] string? Language = null);

/// <summary>Reads and writes the settings file. A missing, unreadable or unknown value means "not chosen yet".</summary>
public sealed class SettingsStore(string path)
{
    private static readonly JsonSerializerOptions Options = new() { WriteIndented = true };

    public string FilePath { get; } = path;

    /// <summary>The saved language code (canonical), or null when none was chosen or the file is unusable.</summary>
    public string? LoadLanguage()
    {
        try
        {
            if (!File.Exists(FilePath))
            {
                return null;
            }

            var settings = JsonSerializer.Deserialize<AppSettings>(File.ReadAllBytes(FilePath), Options);
            return AppLanguages.Canonical(settings?.Language);
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException or JsonException)
        {
            return null;
        }
    }

    /// <summary>Saves the language. Returns false when the code is unknown or the file could not be written.</summary>
    public bool SaveLanguage(string code)
    {
        var canonical = AppLanguages.Canonical(code);
        if (canonical is null)
        {
            return false;
        }

        try
        {
            var directory = Path.GetDirectoryName(FilePath);
            if (!string.IsNullOrEmpty(directory))
            {
                Directory.CreateDirectory(directory);
            }

            var temporary = FilePath + ".tmp";
            File.WriteAllBytes(temporary, JsonSerializer.SerializeToUtf8Bytes(new AppSettings(canonical), Options));
            File.Move(temporary, FilePath, overwrite: true);
            return true;
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
            return false;
        }
    }
}
