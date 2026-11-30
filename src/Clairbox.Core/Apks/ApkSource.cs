using System.Security.Cryptography;
using Clairbox.Core.Catalog;

namespace Clairbox.Core.Apks;

public sealed class ApkVerificationException : Exception
{
    public ApkVerificationException()
    {
    }

    public ApkVerificationException(string message)
        : base(message)
    {
    }

    public ApkVerificationException(string message, Exception innerException)
        : base(message, innerException)
    {
    }
}

/// <summary>Gives a local copy of an app's APK whose size and SHA-256 match the catalog.</summary>
public interface IApkSource
{
    Task<string> FetchAsync(CatalogApp app, CancellationToken cancellationToken = default);
}

/// <summary>Downloads the publisher's APK over HTTPS into a cache folder and checks it before handing it out.</summary>
public sealed class HttpApkSource(HttpClient http, string cacheDirectory) : IApkSource
{
    public async Task<string> FetchAsync(CatalogApp app, CancellationToken cancellationToken = default)
    {
        var install = app.Install;
        if (install.Method != InstallMethods.Apk || install.Url is null || install.Sha256 is null || install.Size is null)
        {
            throw new ArgumentException($"App '{app.Id}' is not installed from an APK.", nameof(app));
        }

        Directory.CreateDirectory(cacheDirectory);
        var target = Path.Combine(cacheDirectory, $"{install.Sha256}.apk");
        if (File.Exists(target) && await HashFileAsync(target, cancellationToken).ConfigureAwait(false) == install.Sha256)
        {
            return target;
        }

        var partial = target + ".part";
        try
        {
            await DownloadAsync(app, install.Url, install.Size.Value, partial, cancellationToken).ConfigureAwait(false);
            var size = new FileInfo(partial).Length;
            var hash = await HashFileAsync(partial, cancellationToken).ConfigureAwait(false);
            if (size != install.Size.Value || hash != install.Sha256)
            {
                throw new ApkVerificationException($"App '{app.Id}': the download does not match the catalog (size or SHA-256).");
            }

            File.Move(partial, target, overwrite: true);
            return target;
        }
        finally
        {
            // Never leave an unchecked file behind.
            File.Delete(partial);
        }
    }

    private async Task DownloadAsync(CatalogApp app, Uri url, long expectedSize, string partial, CancellationToken cancellationToken)
    {
        using (var response = await http.GetAsync(url, HttpCompletionOption.ResponseHeadersRead, cancellationToken)
                   .ConfigureAwait(false))
        {
            response.EnsureSuccessStatusCode();
            if (response.RequestMessage?.RequestUri?.Scheme != Uri.UriSchemeHttps)
            {
                throw new ApkVerificationException($"App '{app.Id}': download left HTTPS.");
            }

            var source = await response.Content.ReadAsStreamAsync(cancellationToken).ConfigureAwait(false);
            await using (source.ConfigureAwait(false))
            {
                var file = new FileStream(partial, FileMode.Create, FileAccess.Write, FileShare.None);
                await using (file.ConfigureAwait(false))
                {
                    await CopyLimitedAsync(source, file, expectedSize, cancellationToken).ConfigureAwait(false);
                }
            }
        }

    }

    private static async Task CopyLimitedAsync(Stream source, Stream target, long expected, CancellationToken cancellationToken)
    {
        var buffer = new byte[81920];
        long total = 0;
        int read;
        while ((read = await source.ReadAsync(buffer, cancellationToken).ConfigureAwait(false)) > 0)
        {
            total += read;
            if (total > expected)
            {
                throw new ApkVerificationException("The download is larger than announced.");
            }

            await target.WriteAsync(buffer.AsMemory(0, read), cancellationToken).ConfigureAwait(false);
        }
    }

    internal static async Task<string> HashFileAsync(string path, CancellationToken cancellationToken)
    {
        var stream = File.OpenRead(path);
        await using (stream.ConfigureAwait(false))
        {
            var hash = await SHA256.HashDataAsync(stream, cancellationToken).ConfigureAwait(false);
            return Convert.ToHexString(hash).ToLowerInvariant();
        }
    }
}
