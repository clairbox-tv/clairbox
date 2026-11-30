using Avalonia.Media.Imaging;
using Avalonia.Platform;

namespace Clairbox.Desktop;

/// <summary>Pictures embedded in the app (Assets/...), read through the avares scheme.</summary>
internal static class AppAssets
{
    /// <summary>The picture, or null when it is not part of the build (the name then stands alone).</summary>
    public static Bitmap? Load(string relativePath)
    {
        try
        {
            var uri = new Uri($"avares://Clairbox/Assets/{relativePath}");
            if (!AssetLoader.Exists(uri))
            {
                return null;
            }

            using var stream = AssetLoader.Open(uri);
            return new Bitmap(stream);
        }
        catch (Exception ex) when (ex is IOException or ArgumentException or InvalidOperationException)
        {
            return null;
        }
    }
}
