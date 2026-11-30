using System.Globalization;

namespace Clairbox.Core.Catalog;

/// <summary>Remembers the highest catalog version accepted on this PC, so an older catalog is refused.</summary>
public sealed class CatalogVersionStore(string path)
{
    public int LastSeen
    {
        get
        {
            try
            {
                return File.Exists(path) && int.TryParse(File.ReadAllText(path).Trim(), NumberStyles.None, CultureInfo.InvariantCulture, out var value)
                    ? value
                    : 0;
            }
            catch (IOException)
            {
                return 0;
            }
        }
    }

    public void Remember(int version)
    {
        if (version <= LastSeen)
        {
            return;
        }

        Directory.CreateDirectory(Path.GetDirectoryName(Path.GetFullPath(path))!);
        File.WriteAllText(path, version.ToString(CultureInfo.InvariantCulture));
    }
}
