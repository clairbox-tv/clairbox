using System.Net;
using System.Security.Cryptography;
using Clairbox.Core.Apks;
using Clairbox.Core.Catalog;

namespace Clairbox.Core.Tests;

public sealed class ApkSourceTests : IDisposable
{
    private static readonly byte[] Payload = [1, 2, 3, 4, 5];
    private readonly string _dir = Path.Combine(Path.GetTempPath(), $"clairbox-{Guid.NewGuid():N}");

    public void Dispose()
    {
        if (Directory.Exists(_dir))
        {
            Directory.Delete(_dir, recursive: true);
        }
    }

    private static CatalogApp App(string sha, long size) => new(
        "x", "X", "P", "com.example.x",
        new AppInstall(InstallMethods.Apk, null, new Uri("https://example.org/x.apk"), sha, size));

    private static string Sha(byte[] data) => Convert.ToHexString(SHA256.HashData(data)).ToLowerInvariant();

    [Fact]
    public async Task MatchingDownloadIsKept()
    {
        using var http = new HttpClient(new StaticHandler(Payload));
        var source = new HttpApkSource(http, _dir);

        var path = await source.FetchAsync(App(Sha(Payload), Payload.Length));

        Assert.Equal(Payload, await File.ReadAllBytesAsync(path));
    }

    [Fact]
    public async Task WrongHashOrSizeIsDeleted()
    {
        using var http = new HttpClient(new StaticHandler(Payload));
        var source = new HttpApkSource(http, _dir);

        await Assert.ThrowsAsync<ApkVerificationException>(() => source.FetchAsync(App(new string('0', 64), Payload.Length)));
        await Assert.ThrowsAsync<ApkVerificationException>(() => source.FetchAsync(App(Sha(Payload), 3)));
        Assert.Empty(Directory.GetFiles(_dir));
    }

    private sealed class StaticHandler(byte[] body) : HttpMessageHandler
    {
        protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken) =>
            Task.FromResult(new HttpResponseMessage(HttpStatusCode.OK) { Content = new ByteArrayContent(body), RequestMessage = request });
    }
}
