namespace Clairbox.Core.Platform;

/// <summary>
/// Where Clairbox keeps its files on each system: the downloaded adb, the undo journal, the APK cache and the settings.
/// Windows: %LOCALAPPDATA%\Clairbox. macOS: ~/Library/Application Support/Clairbox. Linux: $XDG_DATA_HOME/clairbox,
/// or ~/.local/share/clairbox.
/// </summary>
public static class AppPaths
{
    public static string DataDirectory { get; } = ForCurrentSystem();

    public static string SettingsPath => Path.Combine(DataDirectory, "settings.json");

    public static string PlatformTools => Path.Combine(DataDirectory, "platform-tools");

    public static string Journal => Path.Combine(DataDirectory, "journal");

    public static string ApkCache => Path.Combine(DataDirectory, "apk-cache");

    internal static string ForCurrentSystem() =>
        For(
            OperatingSystem.IsWindows() ? "windows" : OperatingSystem.IsMacOS() ? "macos" : "linux",
            Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
            Environment.GetFolderPath(Environment.SpecialFolder.UserProfile),
            Environment.GetEnvironmentVariable("XDG_DATA_HOME"));

    /// <summary>Pure part of <see cref="ForCurrentSystem"/>, unit tested for each system.</summary>
    internal static string For(string system, string localAppData, string home, string? xdgDataHome) => system switch
    {
        "windows" => Path.Combine(localAppData, "Clairbox"),
        "macos" => Path.Combine(home, "Library", "Application Support", "Clairbox"),
        _ => Path.Combine(
            string.IsNullOrWhiteSpace(xdgDataHome) || !Path.IsPathRooted(xdgDataHome)
                ? Path.Combine(home, ".local", "share")
                : xdgDataHome,
            "clairbox"),
    };
}
