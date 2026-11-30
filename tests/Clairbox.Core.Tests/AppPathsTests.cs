using Clairbox.Core.Platform;

namespace Clairbox.Core.Tests;

public class AppPathsTests
{
    [Fact]
    public void WindowsUsesLocalAppData() =>
        Assert.Equal(Path.Combine("C:/Users/a/AppData/Local", "Clairbox"), AppPaths.For("windows", "C:/Users/a/AppData/Local", "C:/Users/a", null));

    [Fact]
    public void MacOsUsesApplicationSupport() =>
        Assert.Equal(Path.Combine("/Users/a", "Library", "Application Support", "Clairbox"), AppPaths.For("macos", "", "/Users/a", null));

    [Fact]
    public void LinuxUsesXdgDataHome() =>
        Assert.Equal(Path.Combine("/data", "clairbox"), AppPaths.For("linux", "", "/home/a", "/data"));

    [Theory]
    [InlineData(null)]
    [InlineData("")]
    [InlineData("relative/path")]
    public void LinuxFallsBackToLocalShare(string? xdg) =>
        Assert.Equal(Path.Combine("/home/a", ".local", "share", "clairbox"), AppPaths.For("linux", "", "/home/a", xdg));

    [Fact]
    public void TheEmbeddedCatalogLoads()
    {
        var loaded = Catalog.EmbeddedCatalog.Load(Path.Combine(Path.GetTempPath(), "clairbox-test-" + Guid.NewGuid().ToString("N")));
        Assert.NotEmpty(loaded.Document.Recipes);
    }

    [Fact]
    public void TheMaintainerPublicKeyIsAValidMinisignKey()
    {
        var key = Catalog.Minisign.PublicKey.Parse(Catalog.EmbeddedCatalog.PublicKey);
        Assert.NotNull(key);
    }

    /// <summary>A catalog change must be signed again: a signature that no longer matches fails here, not on users' PCs.</summary>
    [Fact]
    public void TheShippedSignatureMatchesTheCatalog()
    {
        var loaded = Catalog.EmbeddedCatalog.Load(Path.Combine(Path.GetTempPath(), "clairbox-test-" + Guid.NewGuid().ToString("N")));
        var shipsSignature = typeof(Catalog.EmbeddedCatalog).Assembly.GetManifestResourceNames().Contains("Clairbox.catalog.json.minisig");
        Assert.Equal(shipsSignature, loaded.IsSigned);
    }
}
