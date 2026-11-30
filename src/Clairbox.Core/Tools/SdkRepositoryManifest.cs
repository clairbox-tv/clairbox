using System.Xml;
using System.Xml.Linq;

namespace Clairbox.Core.Tools;

/// <summary>Reads Google's SDK repository manifest (repository2-*.xml), the source sdkmanager itself uses.</summary>
public static class SdkRepositoryManifest
{
    private static readonly string[] RevisionParts = ["major", "minor", "micro"];

    public static readonly Uri RepositoryBase = new("https://dl.google.com/android/repository/");

    public static readonly IReadOnlyList<Uri> ManifestUris =
    [
        new(RepositoryBase, "repository2-3.xml"),
        new(RepositoryBase, "repository2-1.xml"),
    ];

    /// <summary>Finds the stable platform-tools archive for <paramref name="hostOs"/> ("windows", "linux", "macosx").</summary>
    public static PlatformToolsRelease? FindPlatformTools(string manifestXml, string hostOs)
    {
        var settings = new XmlReaderSettings { DtdProcessing = DtdProcessing.Prohibit, XmlResolver = null };
        using var reader = XmlReader.Create(new StringReader(manifestXml), settings);
        var document = XDocument.Load(reader);

        var stableChannel = document.Descendants()
            .Where(e => e.Name.LocalName == "channel" && e.Value.Trim() == "stable")
            .Select(e => (string?)e.Attribute("id"))
            .FirstOrDefault() ?? "channel-0";

        var package = document.Descendants()
            .Where(e => e.Name.LocalName == "remotePackage" && (string?)e.Attribute("path") == "platform-tools")
            .FirstOrDefault(e => Child(e, "channelRef") is not { } channel
                                 || (string?)channel.Attribute("ref") == stableChannel);
        if (package is null)
        {
            return null;
        }

        var revision = Child(package, "revision") is { } rev
            ? string.Join('.', RevisionParts
                .Select(part => Child(rev, part)?.Value.Trim())
                .Where(v => !string.IsNullOrEmpty(v)))
            : "unknown";

        var archive = Child(package, "archives")?.Elements()
            .Where(e => e.Name.LocalName == "archive")
            .FirstOrDefault(e => Child(e, "host-os")?.Value.Trim() == hostOs);
        var complete = archive is null ? null : Child(archive, "complete");
        var url = complete is null ? null : Child(complete, "url")?.Value.Trim();
        var checksum = complete is null ? null : Child(complete, "checksum");
        var sizeText = complete is null ? null : Child(complete, "size")?.Value.Trim();
        if (string.IsNullOrEmpty(url)
            || checksum is null
            || ((string?)checksum.Attribute("type") ?? "sha1") != "sha1"
            || !long.TryParse(sizeText, System.Globalization.NumberStyles.None, System.Globalization.CultureInfo.InvariantCulture, out var size)
            || url.Contains('/', StringComparison.Ordinal)
            || url.Contains("..", StringComparison.Ordinal))
        {
            return null;
        }

        return new PlatformToolsRelease(revision, new Uri(RepositoryBase, url), size, checksum.Value.Trim().ToLowerInvariant());
    }

    private static XElement? Child(XElement parent, string localName) =>
        parent.Elements().FirstOrDefault(e => e.Name.LocalName == localName);
}
