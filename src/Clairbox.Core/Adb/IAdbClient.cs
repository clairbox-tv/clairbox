using Clairbox.Core.Processes;

namespace Clairbox.Core.Adb;

/// <summary>The ADB operations Clairbox needs. Every shell command is a list of validated tokens.</summary>
public interface IAdbClient
{
    Task<bool> StartServerAsync(CancellationToken cancellationToken = default);

    Task<AdbCommandOutcome> ConnectAsync(AdbEndpoint endpoint, CancellationToken cancellationToken = default);

    Task<AdbCommandOutcome> PairAsync(AdbEndpoint endpoint, string pairingCode, CancellationToken cancellationToken = default);

    Task DisconnectAsync(string serial, CancellationToken cancellationToken = default);

    Task<IReadOnlyList<AdbDevice>> ListDevicesAsync(CancellationToken cancellationToken = default);

    Task<IReadOnlyList<MdnsService>> ListMdnsServicesAsync(CancellationToken cancellationToken = default);

    Task<ProcessResult> ShellAsync(string serial, IReadOnlyList<ShellToken> command, CancellationToken cancellationToken = default);

    /// <summary>Installs (or updates, keeping data) a local APK file on the box.</summary>
    Task<ProcessResult> InstallAsync(string serial, string apkPath, CancellationToken cancellationToken = default);

    /// <summary>Restarts adbd in USB mode, which closes its TCP listener (the connection drops).</summary>
    Task<ProcessResult> SwitchToUsbAsync(string serial, CancellationToken cancellationToken = default);
}

/// <summary>Result of an adb command whose exit code is not reliable (connect, pair).</summary>
public sealed record AdbCommandOutcome(bool Succeeded, string Output);
