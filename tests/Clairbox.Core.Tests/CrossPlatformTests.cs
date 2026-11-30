using System.ComponentModel;
using System.IO.Compression;
using System.Net;
using System.Net.Sockets;
using System.Security.Cryptography;
using Clairbox.Core.Discovery;
using Clairbox.Core.Processes;
using Clairbox.Core.Tools;

namespace Clairbox.Core.Tests;

/// <summary>A test that only makes sense where file permissions exist (macOS, Linux).</summary>
public sealed class UnixFactAttribute : FactAttribute
{
    public UnixFactAttribute()
    {
        if (OperatingSystem.IsWindows())
        {
            Skip = "Unix file modes do not exist on Windows.";
        }
    }
}

/// <summary>adb on macOS and Linux: the right archive, an executable adb, no Windows path or ".exe" anywhere.</summary>
public sealed class CrossPlatformTests : IDisposable
{
    private readonly string _root = Path.Combine(Path.GetTempPath(), "clairbox-xplat-" + Guid.NewGuid().ToString("N"));

    public void Dispose()
    {
        if (Directory.Exists(_root))
        {
            Directory.Delete(_root, recursive: true);
        }
    }

    private static string Manifest(string macSha1, long macSize, string linuxSha1, long linuxSize) => $"""
        <?xml version="1.0" encoding="UTF-8" standalone="no"?>
        <sdk:sdk-repository xmlns:sdk="http://schemas.android.com/sdk/android/repo/repository2/03">
          <channel id="channel-0">stable</channel>
          <remotePackage path="platform-tools">
            <revision><major>35</major><minor>0</minor><micro>2</micro></revision>
            <channelRef ref="channel-0"/>
            <archives>
              <archive><complete><size>{macSize}</size><checksum type="sha1">{macSha1}</checksum><url>platform-tools_r35.0.2-darwin.zip</url></complete><host-os>macosx</host-os></archive>
              <archive><complete><size>{linuxSize}</size><checksum type="sha1">{linuxSha1}</checksum><url>platform-tools_r35.0.2-linux.zip</url></complete><host-os>linux</host-os></archive>
              <archive><complete><size>1</size><checksum type="sha1">00</checksum><url>platform-tools_r35.0.2-win.zip</url></complete><host-os>windows</host-os></archive>
            </archives>
          </remotePackage>
        </sdk:sdk-repository>
        """;

    [Theory]
    [InlineData("macosx", "platform-tools_r35.0.2-darwin.zip")]
    [InlineData("linux", "platform-tools_r35.0.2-linux.zip")]
    [InlineData("windows", "platform-tools_r35.0.2-win.zip")]
    public void ChoosesTheArchiveOfTheHostSystem(string hostOs, string file)
    {
        var release = SdkRepositoryManifest.FindPlatformTools(Manifest("aa", 1, "bb", 2), hostOs);

        Assert.NotNull(release);
        Assert.EndsWith("/" + file, release.ArchiveUri.ToString(), StringComparison.Ordinal);
        Assert.StartsWith("https://dl.google.com/android/repository/", release.ArchiveUri.ToString(), StringComparison.Ordinal);
    }

    [Fact]
    public void NoArchiveForAnUnknownSystem() =>
        Assert.Null(SdkRepositoryManifest.FindPlatformTools(Manifest("aa", 1, "bb", 2), "solaris"));

    [Theory]
    [InlineData("macosx", "platform-tools_r35.0.2-darwin.zip")]
    [InlineData("linux", "platform-tools_r35.0.2-linux.zip")]
    public async Task InstallsTheArchiveOfTheHostSystemWithAnAdbWithoutExe(string hostOs, string file)
    {
        var zip = BuildZip(0b111_101_101, ("platform-tools/adb", "fake adb"), ("platform-tools/NOTICE.txt", "notice"));
        var installer = new PlatformToolsInstaller(Http(zip, file), _root, hostOs);

        var installed = await installer.InstallAsync();

        Assert.Equal("adb", Path.GetFileName(installed.AdbPath));
        Assert.True(File.Exists(installed.AdbPath));
        Assert.Equal(installed, installer.FindInstalled());
    }

    [UnixFact]
    [System.Runtime.Versioning.UnsupportedOSPlatform("windows")]
    public async Task AdbIsExecutableAfterExtraction()
    {
        var zip = BuildZip(0b111_101_101, ("platform-tools/adb", "fake adb"), ("platform-tools/NOTICE.txt", "notice"));
        var installer = new PlatformToolsInstaller(Http(zip, "platform-tools_r35.0.2-linux.zip"), _root, "linux");

        var installed = await installer.InstallAsync();

        Assert.True(IsExecutableByAll(installed.AdbPath));
        // The notice file keeps the plain mode from the archive: not executable.
        Assert.Equal(
            UnixFileMode.None,
            File.GetUnixFileMode(Path.Combine(Path.GetDirectoryName(installed.AdbPath)!, "NOTICE.txt")) & UnixFileMode.UserExecute);
    }

    [UnixFact]
    [System.Runtime.Versioning.UnsupportedOSPlatform("windows")]
    public async Task AdbIsExecutableEvenWhenTheArchiveCarriesNoUnixModes()
    {
        // A zip written on Windows has no mode bits at all.
        var zip = BuildZip(0, ("platform-tools/adb", "fake adb"));
        var installer = new PlatformToolsInstaller(Http(zip, "platform-tools_r35.0.2-darwin.zip"), _root, "macosx");

        var installed = await installer.InstallAsync();

        Assert.True(IsExecutableByAll(installed.AdbPath));
    }

    [UnixFact]
    [System.Runtime.Versioning.UnsupportedOSPlatform("windows")]
    public async Task NeverCopiesSetuidFromTheArchive()
    {
        var zip = BuildZip(0b100_111_101_101, ("platform-tools/adb", "fake adb"));
        var installer = new PlatformToolsInstaller(Http(zip, "platform-tools_r35.0.2-linux.zip"), _root, "linux");

        var installed = await installer.InstallAsync();

        Assert.Equal(UnixFileMode.None, File.GetUnixFileMode(installed.AdbPath) & (UnixFileMode.SetUser | UnixFileMode.SetGroup | UnixFileMode.StickyBit));
    }

    [UnixFact]
    [System.Runtime.Versioning.UnsupportedOSPlatform("windows")]
    public async Task AnInstalledAdbThatLostItsExecuteBitIsRepaired()
    {
        var zip = BuildZip(0b111_101_101, ("platform-tools/adb", "fake adb"));
        var installer = new PlatformToolsInstaller(Http(zip, "platform-tools_r35.0.2-linux.zip"), _root, "linux");
        var installed = await installer.InstallAsync();
        File.SetUnixFileMode(installed.AdbPath, UnixFileMode.UserRead | UnixFileMode.UserWrite);

        var found = installer.FindInstalled();

        Assert.NotNull(found);
        Assert.True(IsExecutableByAll(found.AdbPath));
    }

    [Fact]
    public async Task ExtractedFilesStayInsideTheInstallFolder()
    {
        var zip = BuildZip(0b111_101_101, ("platform-tools/adb", "x"), ("platform-tools/lib64/libc++.so", "y"));
        var installer = new PlatformToolsInstaller(Http(zip, "platform-tools_r35.0.2-linux.zip"), _root, "linux");

        await installer.InstallAsync();

        Assert.All(Directory.EnumerateFiles(_root, "*", SearchOption.AllDirectories), file =>
            Assert.StartsWith(Path.GetFullPath(_root), Path.GetFullPath(file), StringComparison.Ordinal));
    }

    [System.Runtime.Versioning.UnsupportedOSPlatform("windows")]
    private static bool IsExecutableByAll(string path)
    {
        var mode = File.GetUnixFileMode(path);
        return mode.HasFlag(UnixFileMode.UserExecute) && mode.HasFlag(UnixFileMode.GroupExecute) && mode.HasFlag(UnixFileMode.OtherExecute);
    }

    private static byte[] BuildZip(int unixMode, params (string Name, string Content)[] entries)
    {
        using var buffer = new MemoryStream();
        using (var archive = new ZipArchive(buffer, ZipArchiveMode.Create, leaveOpen: true))
        {
            foreach (var (name, content) in entries)
            {
                var entry = archive.CreateEntry(name);
                // Executable only for adb, like Google's archive; the mode sits in the upper 16 bits.
                var mode = name.EndsWith("/adb", StringComparison.Ordinal) ? unixMode : unixMode & ~0b001_001_001;
                entry.ExternalAttributes = (0x8000 | mode) << 16;
                using var writer = new StreamWriter(entry.Open());
                writer.Write(content);
            }
        }

        return buffer.ToArray();
    }

    private static HttpClient Http(byte[] zip, string archiveFile)
    {
#pragma warning disable CA5350 // SHA-1 is what Google's manifest publishes.
        var sha1 = Convert.ToHexString(SHA1.HashData(zip)).ToLowerInvariant();
#pragma warning restore CA5350
        return new HttpClient(new Handler(zip, archiveFile, Manifest(sha1, zip.Length, sha1, zip.Length)));
    }

    private sealed class Handler(byte[] zip, string archiveFile, string manifest) : HttpMessageHandler
    {
        protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken)
        {
            var path = request.RequestUri!.AbsolutePath;
            HttpResponseMessage response = path.EndsWith("repository2-3.xml", StringComparison.Ordinal)
                ? new HttpResponseMessage(HttpStatusCode.OK) { Content = new StringContent(manifest) }
                : path.EndsWith(archiveFile, StringComparison.Ordinal)
                    ? new HttpResponseMessage(HttpStatusCode.OK) { Content = new ByteArrayContent(zip) }
                    : new HttpResponseMessage(HttpStatusCode.NotFound);
            return Task.FromResult(response);
        }
    }
}

/// <summary>Process start, TCP probe and network discovery behave the same on every system.</summary>
public class PortableCoreTests
{
    [Fact]
    public async Task TcpPortProbeSeesAnOpenPortThenAClosedOne()
    {
        var listener = new TcpListener(IPAddress.Loopback, 0);
        listener.Start();
        var port = ((IPEndPoint)listener.LocalEndpoint).Port;
        var probe = new TcpPortProbe();

        Assert.True(await probe.IsOpenAsync(IPAddress.Loopback, port, TimeSpan.FromSeconds(5)));

        listener.Stop();
        Assert.False(await probe.IsOpenAsync(IPAddress.Loopback, port, TimeSpan.FromSeconds(5)));
    }

    [Fact]
    public async Task TcpPortProbeStopsWhenCancelled()
    {
        using var cts = new CancellationTokenSource();
        await cts.CancelAsync();

        await Assert.ThrowsAnyAsync<OperationCanceledException>(
            () => new TcpPortProbe().IsOpenAsync(IPAddress.Loopback, 9, TimeSpan.FromSeconds(5), cts.Token));
    }

    [Fact]
    public async Task ProcessRunnerRunsAnExecutableWithoutAnExtension()
    {
        // "dotnet" has no .exe in the call: the OS finds it (dotnet.exe on Windows, dotnet elsewhere).
        var result = await new ProcessRunner().RunAsync("dotnet", ["--version"], TimeSpan.FromSeconds(60));

        Assert.True(result.Succeeded, result.CombinedOutput);
        Assert.False(string.IsNullOrWhiteSpace(result.StandardOutput));
    }

    [Fact]
    public async Task ProcessRunnerReportsAMissingExecutableAsAnException()
    {
        var missing = Path.Combine(Path.GetTempPath(), "clairbox-no-such-adb-" + Guid.NewGuid().ToString("N"));

        await Assert.ThrowsAsync<Win32Exception>(() => new ProcessRunner().RunAsync(missing, ["version"], TimeSpan.FromSeconds(5)));
    }

    [Fact]
    public void LocalNetworksOnlyOfferPrivateIPv4Addresses() =>
        Assert.All(LocalNetworks.CurrentAddresses(), address => Assert.True(LocalNetworks.IsPrivate(address)));

    [Fact]
    public void ScanRangeIsTheSlash24WithoutTheComputerItself()
    {
        var hosts = LocalNetworks.NeighboursInSlash24(IPAddress.Parse("192.168.1.10")).ToList();

        Assert.Equal(253, hosts.Count);
        Assert.DoesNotContain(IPAddress.Parse("192.168.1.10"), hosts);
        Assert.All(hosts, host => Assert.StartsWith("192.168.1.", host.ToString(), StringComparison.Ordinal));
    }
}
