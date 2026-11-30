using Avalonia;
using Avalonia.Media;

namespace Clairbox.Desktop;

/// <summary>Reads the design tokens (colours, sizes, spacing) declared in App.axaml, the only place that defines them.</summary>
internal static class Tokens
{
    public static T Get<T>(string key) =>
        Application.Current is { } app && app.TryGetResource(key, app.ActualThemeVariant, out var found) && found is T value
            ? value
            : throw new InvalidOperationException($"Design token '{key}' is missing or has another type.");

    public static IBrush Brush(string key) => Get<IBrush>(key);
}
