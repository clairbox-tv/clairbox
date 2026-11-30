using System.Reflection;

namespace Clairbox.Core.Catalog;

/// <summary>
/// Loads the catalog shipped inside Clairbox (embedded in this assembly, so the desktop app and the command line share it)
/// and checks it before anything uses it.
/// </summary>
public static class EmbeddedCatalog
{
    /// <summary>
    /// The maintainer's catalog signing public key (minisign key id 6F37D278BE655AEC). The private key never enters the
    /// repository. Release builds refuse a catalog without a valid signature by this key; preview builds show a warning.
    /// </summary>
    internal const string PublicKey = "RWTsWmW+eNI3byS5HNCkiPp4dnGVawjShBPFcBJq5doof/yj1P+pO2v2";

#if CLAIRBOX_PREVIEW
    private const bool AllowUnsigned = true;
#else
    private const bool AllowUnsigned = false;
#endif

    public static LoadedCatalog Load(string dataDirectory)
    {
        var assembly = typeof(EmbeddedCatalog).Assembly;
        var json = ReadResource(assembly, "Clairbox.catalog.json")
            ?? throw new CatalogException(CatalogError.Malformed, "missing");
        var signatureBytes = ReadResource(assembly, "Clairbox.catalog.json.minisig");
        var signature = signatureBytes is null ? null : System.Text.Encoding.UTF8.GetString(signatureBytes);
        var key = PublicKey.Length == 0 ? null : Minisign.PublicKey.Parse(PublicKey);
        var versions = new CatalogVersionStore(Path.Combine(dataDirectory, "catalog-version"));

        var loaded = CatalogLoader.Load(json, signature, key, AllowUnsigned, versions.LastSeen, DateTimeOffset.UtcNow);
        if (loaded.IsSigned)
        {
            versions.Remember(loaded.Document.Version);
        }

        return loaded;
    }

    private static byte[]? ReadResource(Assembly assembly, string name)
    {
        using var stream = assembly.GetManifestResourceStream(name);
        if (stream is null)
        {
            return null;
        }

        using var memory = new MemoryStream();
        stream.CopyTo(memory);
        return memory.ToArray();
    }
}
