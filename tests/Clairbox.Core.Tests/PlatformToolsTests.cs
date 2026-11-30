using System.IO.Compression;
using System.Net;
using System.Security.Cryptography;
using Clairbox.Core.Tools;

namespace Clairbox.Core.Tests;

public sealed class PlatformToolsTests : IDisposable
{
    private readonly string _root = Path.Combine(Path.GetTempPath(), "clairbox-tests-" + Guid.NewGuid().ToString("N"));

    public void Dispose()
    {
        if (Directory.Exists(_root))
        {
            Directory.Delete(_root, recursive: true);
        }
    }

    private static string Manifest(string sha1, long size, string url = "platform-tools_r35.0.2-win.zip") => $"""
        <?xml version="1.0" encoding="UTF-8" standalone="no"?>
        <sdk:sdk-repository xmlns:sdk="http://schemas.android.com/sdk/android/repo/repository2/03">
          <channel id="channel-0">stable</channel>
          <channel id="channel-3">canary</channel>
          <remotePackage path="platform-tools">
            <revision><major>36</major><minor>0</minor><micro>0</micro><preview>1</preview></revision>
            <channelRef ref="channel-3"/>
            <archives><archive><complete><size>1</size><checksum type="sha1">00</checksum><url>canary-win.zip</url></complete><host-os>windows</host-os></archive></archives>
          </remotePackage>
          <remotePackage path="platform-tools">
            <revision><major>35</major><minor>0</minor><micro>2</micro></revision>
            <channelRef ref="channel-0"/>
            <archives>
              <archive><complete><size>10</size><checksum type="sha1">aa</checksum><url>platform-tools_r35.0.2-linux.zip</url></complete><host-os>linux</host-os></archive>
              <archive><complete><size>{size}</size><checksum type="sha1">{sha1}</checksum><url>{url}</url></complete><host-os>windows</host-os></archive>
            </archives>
          </remotePackage>
        </sdk:sdk-repository>
        """;

    [Fact]
    public void FindsStableWindowsArchive()
    {
        var release = SdkRepositoryManifest.FindPlatformTools(Manifest("ABCDEF", 42), "windows");

        Assert.NotNull(release);
        Assert.Equal("35.0.2", release.Revision);
        Assert.Equal("https://dl.google.com/android/repository/platform-tools_r35.0.2-win.zip", release.ArchiveUri.ToString());
        Assert.Equal(42, release.Size);
        Assert.Equal("abcdef", release.Sha1);
    }

    [Theory]
    [InlineData("../evil.zip")]
    [InlineData("https://evil.example/pt.zip")]
    public void RejectsArchiveUrlsOutsideGoogleRepository(string url) =>
        Assert.Null(SdkRepositoryManifest.FindPlatformTools(Manifest("aa", 1, url), "windows"));

    [Fact]
    public void RejectsDtd()
    {
        const string xml = """<?xml version="1.0"?><!DOCTYPE x [<!ENTITY e SYSTEM "file:///etc/passwd">]><x>&e;</x>""";
        Assert.ThrowsAny<System.Xml.XmlException>(() => SdkRepositoryManifest.FindPlatformTools(xml, "windows"));
    }

    [Fact]
    public async Task DownloadsVerifiesAndExtracts()
    {
        var zip = BuildZip(("platform-tools/adb.exe", "fake adb"), ("platform-tools/AdbWinApi.dll", "dll"));
        var installer = new PlatformToolsInstaller(Http(zip, Manifest(Sha1(zip), zip.Length)), _root, "windows");

        var installed = await installer.InstallAsync();

        Assert.True(File.Exists(installed.AdbPath));
        Assert.Equal("35.0.2", installed.Revision);
        Assert.Equal(Convert.ToHexString(SHA256.HashData(zip)).ToLowerInvariant(), installed.ArchiveSha256);
        Assert.Equal(installed, installer.FindInstalled());
        Assert.Empty(Directory.GetFiles(_root, "*.zip"));
    }

    [Fact]
    public async Task RefusesAnArchiveWithTheWrongChecksum()
    {
        var zip = BuildZip(("platform-tools/adb.exe", "fake adb"));
        var installer = new PlatformToolsInstaller(Http(zip, Manifest(new string('0', 40), zip.Length)), _root, "windows");

        var error = await Assert.ThrowsAsync<PlatformToolsException>(() => installer.InstallAsync());

        Assert.Equal(PlatformToolsError.ChecksumMismatch, error.Error);
        Assert.Null(installer.FindInstalled());
    }

    [Fact]
    public void RefusesZipSlip()
    {
        Directory.CreateDirectory(_root);
        var path = Path.Combine(_root, "evil.zip");
        File.WriteAllBytes(path, BuildZip(("../outside.txt", "x")));

        var error = Assert.Throws<PlatformToolsException>(() => PlatformToolsInstaller.ExtractSafely(path, Path.Combine(_root, "out")));

        Assert.Equal(PlatformToolsError.ArchiveInvalid, error.Error);
        Assert.False(File.Exists(Path.Combine(_root, "outside.txt")));
    }

    private static string Sha1(byte[] data) =>
#pragma warning disable CA5350
        Convert.ToHexString(SHA1.HashData(data)).ToLowerInvariant();
#pragma warning restore CA5350

    private static byte[] BuildZip(params (string Name, string Content)[] entries)
    {
        using var buffer = new MemoryStream();
        using (var archive = new ZipArchive(buffer, ZipArchiveMode.Create, leaveOpen: true))
        {
            foreach (var (name, content) in entries)
            {
                using var writer = new StreamWriter(archive.CreateEntry(name).Open());
                writer.Write(content);
            }
        }

        return buffer.ToArray();
    }

    private static HttpClient Http(byte[] zip, string manifest) => new(new StubHandler(zip, manifest));

    private sealed class StubHandler(byte[] zip, string manifest) : HttpMessageHandler
    {
        protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken)
        {
            var path = request.RequestUri!.AbsolutePath;
            HttpResponseMessage response = path.EndsWith("repository2-3.xml", StringComparison.Ordinal)
                ? new HttpResponseMessage(HttpStatusCode.OK) { Content = new StringContent(manifest) }
                : path.EndsWith("platform-tools_r35.0.2-win.zip", StringComparison.Ordinal)
                    ? new HttpResponseMessage(HttpStatusCode.OK) { Content = new ByteArrayContent(zip) }
                    : new HttpResponseMessage(HttpStatusCode.NotFound);
            return Task.FromResult(response);
        }
    }
}
