namespace Clairbox.Core.Tools;

/// <summary>One downloadable platform-tools archive, as listed in Google's SDK repository manifest.</summary>
public sealed record PlatformToolsRelease(string Revision, Uri ArchiveUri, long Size, string Sha1);
