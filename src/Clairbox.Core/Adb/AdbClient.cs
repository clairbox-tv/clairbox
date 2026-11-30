using System.Text.RegularExpressions;
using Clairbox.Core.Processes;

namespace Clairbox.Core.Adb;

/// <summary><see cref="IAdbClient"/> backed by Google's adb executable.</summary>
public sealed partial class AdbClient : IAdbClient
{
    private static readonly TimeSpan ShortTimeout = TimeSpan.FromSeconds(10);
    private static readonly TimeSpan ShellTimeout = TimeSpan.FromSeconds(30);

    private readonly string _adbPath;
    private readonly IProcessRunner _runner;

    public AdbClient(string adbPath, IProcessRunner runner)
    {
        _adbPath = adbPath;
        _runner = runner;
    }

    public async Task<bool> StartServerAsync(CancellationToken cancellationToken = default)
    {
        var result = await RunAsync(["start-server"], TimeSpan.FromSeconds(20), cancellationToken).ConfigureAwait(false);
        return result.Succeeded;
    }

    public async Task<AdbCommandOutcome> ConnectAsync(AdbEndpoint endpoint, CancellationToken cancellationToken = default)
    {
        var result = await RunAsync(["connect", endpoint.ToString()], ShortTimeout, cancellationToken).ConfigureAwait(false);
        return new AdbCommandOutcome(
            !result.TimedOut && AdbOutputParser.IsConnectSuccess(result.CombinedOutput),
            result.CombinedOutput);
    }

    public async Task<AdbCommandOutcome> PairAsync(
        AdbEndpoint endpoint,
        string pairingCode,
        CancellationToken cancellationToken = default)
    {
        if (!PairingCode().IsMatch(pairingCode))
        {
            return new AdbCommandOutcome(false, "Invalid pairing code.");
        }

        var result = await RunAsync(["pair", endpoint.ToString(), pairingCode], ShortTimeout * 2, cancellationToken)
            .ConfigureAwait(false);
        return new AdbCommandOutcome(
            !result.TimedOut && AdbOutputParser.IsPairSuccess(result.CombinedOutput),
            result.CombinedOutput);
    }

    public Task DisconnectAsync(string serial, CancellationToken cancellationToken = default) =>
        RunAsync(["disconnect", ValidSerial(serial)], ShortTimeout, cancellationToken);

    public async Task<IReadOnlyList<AdbDevice>> ListDevicesAsync(CancellationToken cancellationToken = default)
    {
        var result = await RunAsync(["devices", "-l"], ShortTimeout, cancellationToken).ConfigureAwait(false);
        return result.Succeeded ? AdbOutputParser.ParseDevices(result.StandardOutput) : [];
    }

    public async Task<IReadOnlyList<MdnsService>> ListMdnsServicesAsync(CancellationToken cancellationToken = default)
    {
        var result = await RunAsync(["mdns", "services"], ShortTimeout, cancellationToken).ConfigureAwait(false);
        return result.Succeeded ? AdbOutputParser.ParseMdnsServices(result.StandardOutput) : [];
    }

    public Task<ProcessResult> ShellAsync(
        string serial,
        IReadOnlyList<ShellToken> command,
        CancellationToken cancellationToken = default)
    {
        if (command.Count == 0)
        {
            throw new ArgumentException("Empty shell command.", nameof(command));
        }

        var arguments = new List<string> { "-s", ValidSerial(serial), "shell" };
        arguments.AddRange(command.Select(token => token.Value));
        return RunAsync(arguments, ShellTimeout, cancellationToken);
    }

    public Task<ProcessResult> InstallAsync(string serial, string apkPath, CancellationToken cancellationToken = default) =>
        // The path travels as a process argument to the local adb, never through the box's shell.
        RunAsync(["-s", ValidSerial(serial), "install", "-r", apkPath], TimeSpan.FromMinutes(5), cancellationToken);

    public Task<ProcessResult> SwitchToUsbAsync(string serial, CancellationToken cancellationToken = default) =>
        RunAsync(["-s", ValidSerial(serial), "usb"], ShortTimeout, cancellationToken);

    private Task<ProcessResult> RunAsync(IReadOnlyList<string> arguments, TimeSpan timeout, CancellationToken cancellationToken) =>
        _runner.RunAsync(_adbPath, arguments, timeout, cancellationToken);

    private static string ValidSerial(string serial) =>
        ShellToken.IsSafe(serial) ? serial : throw new ArgumentException($"Unsafe device serial: '{serial}'.", nameof(serial));

    [GeneratedRegex(@"^[0-9]{6}\z")]
    private static partial Regex PairingCode();
}
