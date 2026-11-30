using Clairbox.Core.Adb;
using Clairbox.Core.Processes;

namespace Clairbox.Core.Tests.Fakes;

/// <summary>A <see cref="FakeBox"/> that also writes down every call, including connect, disconnect and the USB switch.</summary>
internal sealed class RecordingBox : IAdbClient
{
    private readonly FakeBox _box;

    public RecordingBox(FakeBox box) => _box = box;

    public List<string> Calls { get; } = [];

    /// <summary>While set, every shell command waits for it: the window stays busy until the test releases it.</summary>
    public TaskCompletionSource? ShellGate { get; set; }

    public Task<bool> StartServerAsync(CancellationToken cancellationToken = default) => _box.StartServerAsync(cancellationToken);

    public Task<AdbCommandOutcome> ConnectAsync(AdbEndpoint endpoint, CancellationToken cancellationToken = default)
    {
        Calls.Add($"connect {endpoint}");
        return Task.FromResult(new AdbCommandOutcome(true, $"connected to {endpoint}"));
    }

    public Task<AdbCommandOutcome> PairAsync(AdbEndpoint endpoint, string pairingCode, CancellationToken cancellationToken = default)
    {
        Calls.Add($"pair {endpoint}");
        return _box.PairAsync(endpoint, pairingCode, cancellationToken);
    }

    public Task DisconnectAsync(string serial, CancellationToken cancellationToken = default)
    {
        Calls.Add($"disconnect {serial}");
        return _box.DisconnectAsync(serial, cancellationToken);
    }

    public Task<IReadOnlyList<AdbDevice>> ListDevicesAsync(CancellationToken cancellationToken = default) =>
        _box.ListDevicesAsync(cancellationToken);

    public Task<IReadOnlyList<MdnsService>> ListMdnsServicesAsync(CancellationToken cancellationToken = default) =>
        _box.ListMdnsServicesAsync(cancellationToken);

    public async Task<ProcessResult> ShellAsync(string serial, IReadOnlyList<ShellToken> command, CancellationToken cancellationToken = default)
    {
        Calls.Add("shell " + string.Join(' ', command.Select(token => token.Value)));
        if (ShellGate is { } gate)
        {
            await gate.Task;
        }

        return await _box.ShellAsync(serial, command, cancellationToken);
    }

    public Task<ProcessResult> InstallAsync(string serial, string apkPath, CancellationToken cancellationToken = default)
    {
        Calls.Add($"install {Path.GetFileName(apkPath)}");
        return _box.InstallAsync(serial, apkPath, cancellationToken);
    }

    public Task<ProcessResult> SwitchToUsbAsync(string serial, CancellationToken cancellationToken = default)
    {
        Calls.Add("usb");
        return _box.SwitchToUsbAsync(serial, cancellationToken);
    }
}
