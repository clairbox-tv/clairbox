using System.IO.Compression;
using System.Security.Cryptography;

namespace Clairbox.Core.Tools;

/// <summary>Where the adb executable lives once installed.</summary>
public sealed record InstalledPlatformTools(string Revision, string AdbPath, string ArchiveSha256);

/// <summary>
/// Downloads Google's platform-tools (adb) from dl.google.com on first launch instead of redistributing it, and
/// checks the size and checksum published in Google's own repository manifest before extracting.
/// </summary>
public sealed class PlatformToolsInstaller
{
    private readonly HttpClient _http;
    private readonly string _installRoot;
    private readonly string _hostOs;

    public PlatformToolsInstaller(HttpClient http, string installRoot, string? hostOs = null)
    {
        _http = http;
        _installRoot = installRoot;
        _hostOs = hostOs ?? (OperatingSystem.IsWindows() ? "windows" : OperatingSystem.IsMacOS() ? "macosx" : "linux");
    }

    private string AdbFileName => _hostOs == "windows" ? "adb.exe" : "adb";

    /// <summary>The most recent installed copy, if any.</summary>
    public InstalledPlatformTools? FindInstalled()
    {
        if (!Directory.Exists(_installRoot))
        {
            return null;
        }

        return Directory.EnumerateDirectories(_installRoot)
            .Select(dir => (dir, adb: Path.Combine(dir, "platform-tools", AdbFileName), marker: Path.Combine(dir, "sha256.txt")))
            .Where(x => File.Exists(x.adb) && File.Exists(x.marker))
            .Select(x =>
            {
                EnsureExecutable(x.adb);
                return x;
            })
            .OrderByDescending(x => Path.GetFileName(x.dir), StringComparer.Ordinal)
            .Select(x => new InstalledPlatformTools(Path.GetFileName(x.dir), x.adb, File.ReadAllText(x.marker).Trim()))
            .FirstOrDefault();
    }

    public async Task<InstalledPlatformTools> InstallAsync(
        IProgress<double>? progress = null,
        CancellationToken cancellationToken = default)
    {
        var release = await FetchReleaseAsync(cancellationToken).ConfigureAwait(false)
                      ?? throw new PlatformToolsException(PlatformToolsError.ManifestUnavailable);

        var targetDir = Path.Combine(_installRoot, SafeDirectoryName(release.Revision));
        var adbPath = Path.Combine(targetDir, "platform-tools", AdbFileName);
        var marker = Path.Combine(targetDir, "sha256.txt");
        if (File.Exists(adbPath) && File.Exists(marker))
        {
            EnsureExecutable(adbPath);
            return new InstalledPlatformTools(release.Revision, adbPath, (await File.ReadAllTextAsync(marker, cancellationToken).ConfigureAwait(false)).Trim());
        }

        Directory.CreateDirectory(_installRoot);
        var archivePath = Path.Combine(_installRoot, $"download-{Guid.NewGuid():N}.zip");
        try
        {
            await DownloadAsync(release, archivePath, progress, cancellationToken).ConfigureAwait(false);
            var (sha1, sha256) = await HashAsync(archivePath, cancellationToken).ConfigureAwait(false);
            if (new FileInfo(archivePath).Length != release.Size || !string.Equals(sha1, release.Sha1, StringComparison.Ordinal))
            {
                throw new PlatformToolsException(PlatformToolsError.ChecksumMismatch);
            }

            var staging = targetDir + ".partial";
            if (Directory.Exists(staging))
            {
                Directory.Delete(staging, recursive: true);
            }

            ExtractSafely(archivePath, staging);
            var stagedAdb = Path.Combine(staging, "platform-tools", AdbFileName);
            if (!File.Exists(stagedAdb))
            {
                throw new PlatformToolsException(PlatformToolsError.ArchiveInvalid);
            }

            // Whatever permission bits the archive carried, adb itself must be startable (macOS, Linux).
            EnsureExecutable(stagedAdb);

            await File.WriteAllTextAsync(Path.Combine(staging, "sha256.txt"), sha256, cancellationToken).ConfigureAwait(false);
            if (Directory.Exists(targetDir))
            {
                Directory.Delete(targetDir, recursive: true);
            }

            Directory.Move(staging, targetDir);
            return new InstalledPlatformTools(release.Revision, adbPath, sha256);
        }
        finally
        {
            if (File.Exists(archivePath))
            {
                File.Delete(archivePath);
            }
        }
    }

    internal async Task<PlatformToolsRelease?> FetchReleaseAsync(CancellationToken cancellationToken)
    {
        foreach (var uri in SdkRepositoryManifest.ManifestUris)
        {
            try
            {
                var xml = await _http.GetStringAsync(uri, cancellationToken).ConfigureAwait(false);
                var release = SdkRepositoryManifest.FindPlatformTools(xml, _hostOs);
                if (release is not null)
                {
                    return release;
                }
            }
            catch (HttpRequestException)
            {
                // Try the next manifest.
            }
            catch (System.Xml.XmlException)
            {
                // Try the next manifest.
            }
        }

        return null;
    }

    private async Task DownloadAsync(
        PlatformToolsRelease release,
        string path,
        IProgress<double>? progress,
        CancellationToken cancellationToken)
    {
        using var response = await _http.GetAsync(release.ArchiveUri, HttpCompletionOption.ResponseHeadersRead, cancellationToken)
            .ConfigureAwait(false);
        if (!response.IsSuccessStatusCode)
        {
            throw new PlatformToolsException(PlatformToolsError.DownloadFailed);
        }

        await using var source = await response.Content.ReadAsStreamAsync(cancellationToken).ConfigureAwait(false);
        await using var target = File.Create(path);
        var buffer = new byte[81920];
        long total = 0;
        int read;
        while ((read = await source.ReadAsync(buffer, cancellationToken).ConfigureAwait(false)) > 0)
        {
            total += read;
            if (total > release.Size)
            {
                throw new PlatformToolsException(PlatformToolsError.ChecksumMismatch);
            }

            await target.WriteAsync(buffer.AsMemory(0, read), cancellationToken).ConfigureAwait(false);
            progress?.Report(release.Size == 0 ? 0 : (double)total / release.Size);
        }
    }

    private static async Task<(string Sha1, string Sha256)> HashAsync(string path, CancellationToken cancellationToken)
    {
        await using var stream = File.OpenRead(path);
#pragma warning disable CA5350 // SHA-1 is what Google's manifest publishes; SHA-256 is recorded as well.
        var sha1 = Convert.ToHexString(await SHA1.HashDataAsync(stream, cancellationToken).ConfigureAwait(false));
#pragma warning restore CA5350
        stream.Position = 0;
        var sha256 = Convert.ToHexString(await SHA256.HashDataAsync(stream, cancellationToken).ConfigureAwait(false));
        return (sha1.ToLowerInvariant(), sha256.ToLowerInvariant());
    }

    /// <summary>Extracts a zip, refusing any entry that would land outside <paramref name="destination"/>.</summary>
    internal static void ExtractSafely(string archivePath, string destination)
    {
        var root = Path.GetFullPath(destination) + Path.DirectorySeparatorChar;
        using var zip = ZipFile.OpenRead(archivePath);
        foreach (var entry in zip.Entries)
        {
            var target = Path.GetFullPath(Path.Combine(root, entry.FullName));
            if (!target.StartsWith(root, StringComparison.Ordinal))
            {
                throw new PlatformToolsException(PlatformToolsError.ArchiveInvalid);
            }

            if (entry.FullName.EndsWith('/'))
            {
                Directory.CreateDirectory(target);
                continue;
            }

            Directory.CreateDirectory(Path.GetDirectoryName(target)!);
            entry.ExtractToFile(target, overwrite: true);
            ApplyUnixMode(entry, target);
        }
    }

    private const UnixFileMode ExecutableMode =
        UnixFileMode.UserRead | UnixFileMode.UserWrite | UnixFileMode.UserExecute
        | UnixFileMode.GroupRead | UnixFileMode.GroupExecute
        | UnixFileMode.OtherRead | UnixFileMode.OtherExecute;

    private const UnixFileMode PlainMode =
        UnixFileMode.UserRead | UnixFileMode.UserWrite | UnixFileMode.GroupRead | UnixFileMode.OtherRead;

    private const UnixFileMode AnyExecute = UnixFileMode.UserExecute | UnixFileMode.GroupExecute | UnixFileMode.OtherExecute;

    /// <summary>
    /// macOS and Linux: files that were executable in the archive (adb, fastboot...) stay executable, the others are plain
    /// files. Only the read/write/execute bits are taken from the archive: never setuid, setgid or sticky.
    /// </summary>
    private static void ApplyUnixMode(ZipArchiveEntry entry, string path)
    {
        if (OperatingSystem.IsWindows())
        {
            return;
        }

        // A zip made on Unix keeps the file mode in the upper 16 bits of the external attributes.
        var archived = (UnixFileMode)((entry.ExternalAttributes >> 16) & 0x1FF);
        File.SetUnixFileMode(path, (archived & AnyExecute) != 0 ? ExecutableMode : PlainMode);
    }

    /// <summary>Makes sure adb can be started (nothing to do on Windows, where the .exe extension is enough).</summary>
    internal static void EnsureExecutable(string path)
    {
        if (OperatingSystem.IsWindows())
        {
            return;
        }

        try
        {
            if ((File.GetUnixFileMode(path) & ExecutableMode) != ExecutableMode)
            {
                File.SetUnixFileMode(path, ExecutableMode);
            }
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
            // Best effort: starting adb reports the problem.
        }
    }

    private static string SafeDirectoryName(string revision) =>
        new(revision.Where(c => char.IsAsciiLetterOrDigit(c) || c == '.').ToArray());
}

public enum PlatformToolsError
{
    ManifestUnavailable,
    DownloadFailed,
    ChecksumMismatch,
    ArchiveInvalid,
}

public sealed class PlatformToolsException : Exception
{
    public PlatformToolsException(PlatformToolsError error)
        : base($"platform-tools install failed: {error}") => Error = error;

    public PlatformToolsException()
    {
    }

    public PlatformToolsException(string message)
        : base(message)
    {
    }

    public PlatformToolsException(string message, Exception innerException)
        : base(message, innerException)
    {
    }

    public PlatformToolsError Error { get; }
}
