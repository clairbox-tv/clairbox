using System.Globalization;
using Clairbox.Core.Adb;
using Clairbox.Core.Apks;
using Clairbox.Core.Catalog;
using Clairbox.Core.Discovery;
using Clairbox.Core.Platform;
using Clairbox.Core.Processes;
using Clairbox.Core.Recipes;
using Clairbox.Core.Tools;

namespace Clairbox.Cli;

/// <summary>Exit codes, documented in <c>clairbox --help</c>.</summary>
internal static class ExitCodes
{
    public const int Ok = 0;
    public const int Unexpected = 1;
    public const int Usage = 2;
    public const int AdbUnavailable = 3;
    public const int CannotConnect = 4;
    public const int ApplyFailed = 5;
    public const int UndoIncomplete = 6;
    public const int AccessStillOpen = 7;
    public const int NotConfirmed = 8;
    public const int NothingFound = 9;
    public const int Interrupted = 130;
}

/// <summary>An adb that is ready to use, or why it is not.</summary>
internal sealed record AdbHandle(IAdbClient? Client, string? Error);

/// <summary>Everything the commands touch outside themselves, so that tests can replace the box, the network and the terminal.</summary>
internal sealed class CliContext
{
    public required TextWriter Out { get; init; }

    public required TextWriter Err { get; init; }

    public required TextReader In { get; init; }

    /// <summary>True when standard input is not a terminal (a pipe, a file, a CI job): no question can be asked.</summary>
    public required bool InputRedirected { get; init; }

    public required bool French { get; init; }


    /// <summary>Gets adb: the given path, else the copy Clairbox downloaded (same folder as the desktop app), downloading it if needed.</summary>
    public required Func<string?, CancellationToken, Task<AdbHandle>> CreateAdb { get; init; }

    public required IPortProbe Probe { get; init; }

    public required IJournalStore Journal { get; init; }

    public required IApkSource Apks { get; init; }

    public required Func<LoadedCatalog> LoadCatalog { get; init; }

    /// <summary>How long to wait for the user to accept this computer on the TV.</summary>
    public TimeSpan AcceptTimeout { get; init; } = TimeSpan.FromSeconds(90);

    public TimeSpan PollInterval { get; init; } = TimeSpan.FromSeconds(2);

    public TimeSpan CloseRetryDelay { get; init; } = TimeSpan.FromSeconds(1);

    /// <summary>Waiting for the private DNS check: kept at the engine's default unless a test shortens it.</summary>
    public TimeSpan InternetRetryDelay { get; init; } = TimeSpan.FromSeconds(3);

    /// <summary>The real thing: the console, Google's adb in the shared data folder, the shared journal and the embedded catalog.</summary>
    public static CliContext CreateDefault()
    {
        var culture = CultureInfo.CurrentUICulture;
        var http = new HttpClient { Timeout = TimeSpan.FromMinutes(5) };
        var data = AppPaths.DataDirectory;
        var french = Texts.IsFrench(culture);
        return new CliContext
        {
            Out = Console.Out,
            Err = Console.Error,
            In = Console.In,
            InputRedirected = Console.IsInputRedirected,
            French = french,
            Probe = new TcpPortProbe(),
            Journal = new FileJournalStore(AppPaths.Journal),
            Apks = new HttpApkSource(http, AppPaths.ApkCache),
            LoadCatalog = () => EmbeddedCatalog.Load(data),
            CreateAdb = (path, ct) => ResolveAdbAsync(path, http, french, Console.Out, ct),
        };
    }

    private static async Task<AdbHandle> ResolveAdbAsync(string? path, HttpClient http, bool french, TextWriter output, CancellationToken ct)
    {
        var runner = new ProcessRunner();
        if (path is not null)
        {
            return File.Exists(path)
                ? new AdbHandle(new AdbClient(path, runner), null)
                : new AdbHandle(null, path + ": not found");
        }

        var installer = new PlatformToolsInstaller(http, AppPaths.PlatformTools);
        var installed = installer.FindInstalled();
        if (installed is null)
        {
            // The only network call besides the catalog: Google's own repository, size and checksum verified.
            await output.WriteLineAsync(Texts.Get(T.ToolsDownloading, french)).ConfigureAwait(false);
            try
            {
                installed = await installer.InstallAsync(null, ct).ConfigureAwait(false);
            }
            catch (Exception ex) when (ex is PlatformToolsException or HttpRequestException or IOException
                                           or UnauthorizedAccessException or TaskCanceledException)
            {
                ct.ThrowIfCancellationRequested();
                return new AdbHandle(null, ex is PlatformToolsException p ? p.Error.ToString() : ex.GetType().Name + ": " + ex.Message);
            }
        }

        await output.WriteLineAsync(Texts.Format(T.ToolsReady, french, installed.Revision)).ConfigureAwait(false);
        return new AdbHandle(new AdbClient(installed.AdbPath, runner), null);
    }
}
