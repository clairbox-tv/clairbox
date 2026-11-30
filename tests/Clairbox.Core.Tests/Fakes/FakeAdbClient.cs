using Clairbox.Core.Adb;
using Clairbox.Core.Processes;

namespace Clairbox.Core.Tests.Fakes;

internal sealed class FakeAdbClient : IAdbClient
{
    private readonly Dictionary<string, string> _shellOutputs = new(StringComparer.Ordinal);

    public List<string> Calls { get; } = [];

    public IReadOnlyList<MdnsService> MdnsServices { get; set; } = [];

    public FakeAdbClient WithShell(string command, string output)
    {
        _shellOutputs[command] = output;
        return this;
    }

    public Task<bool> StartServerAsync(CancellationToken cancellationToken = default) => Task.FromResult(true);

    public Task<AdbCommandOutcome> ConnectAsync(AdbEndpoint endpoint, CancellationToken cancellationToken = default)
    {
        Calls.Add($"connect {endpoint}");
        return Task.FromResult(new AdbCommandOutcome(true, $"connected to {endpoint}"));
    }

    public Task<AdbCommandOutcome> PairAsync(AdbEndpoint endpoint, string pairingCode, CancellationToken cancellationToken = default)
    {
        Calls.Add($"pair {endpoint}");
        return Task.FromResult(new AdbCommandOutcome(true, "Successfully paired"));
    }

    public Task DisconnectAsync(string serial, CancellationToken cancellationToken = default)
    {
        Calls.Add($"disconnect {serial}");
        return Task.CompletedTask;
    }

    public Task<IReadOnlyList<AdbDevice>> ListDevicesAsync(CancellationToken cancellationToken = default) =>
        Task.FromResult<IReadOnlyList<AdbDevice>>([]);

    public Task<IReadOnlyList<MdnsService>> ListMdnsServicesAsync(CancellationToken cancellationToken = default) =>
        Task.FromResult(MdnsServices);

    public Task<ProcessResult> ShellAsync(string serial, IReadOnlyList<ShellToken> command, CancellationToken cancellationToken = default)
    {
        var text = string.Join(' ', command.Select(t => t.Value));
        Calls.Add($"shell {text}");
        var output = _shellOutputs.TryGetValue(text, out var value) ? value : string.Empty;
        return Task.FromResult(new ProcessResult(0, output, string.Empty, false));
    }

    public Task<ProcessResult> InstallAsync(string serial, string apkPath, CancellationToken cancellationToken = default)
    {
        Calls.Add($"install {apkPath}");
        return Task.FromResult(new ProcessResult(0, "Success", string.Empty, false));
    }

    public Task<ProcessResult> SwitchToUsbAsync(string serial, CancellationToken cancellationToken = default)
    {
        Calls.Add("usb");
        return Task.FromResult(new ProcessResult(0, "restarting in USB mode", string.Empty, false));
    }
}
