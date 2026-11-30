using Clairbox.Core.Adb;
using Clairbox.Core.Discovery;

namespace Clairbox.Core.Security;

/// <summary>Outcome of closing network ADB on a box.</summary>
public enum CloseOutcome
{
    /// <summary>No ADB port answers any more: the box is closed.</summary>
    Closed,

    /// <summary>A port still answers: the user must switch debugging off on the TV.</summary>
    StillOpen,
}

/// <summary>The report shown on the last screen.</summary>
public sealed record CloseReport(CloseOutcome Outcome, IReadOnlyList<int> OpenPorts);

/// <summary>
/// Closes network ADB at the end of every session, error or not, then checks from the PC that it is really closed.
/// Leaving port 5555 open on a home network is how ADB botnets take over TV boxes.
/// </summary>
public sealed class AdbAccessCloser
{
    private readonly IAdbClient _adb;
    private readonly IPortProbe _probe;
    private readonly TimeSpan _retryDelay;
    private readonly int _attempts;

    public AdbAccessCloser(IAdbClient adb, IPortProbe probe, TimeSpan? retryDelay = null, int attempts = 6)
    {
        _adb = adb;
        _probe = probe;
        _retryDelay = retryDelay ?? TimeSpan.FromSeconds(1);
        _attempts = attempts;
    }

    /// <param name="serial">The adb serial of the session ("ip:port").</param>
    /// <param name="endpoint">The endpoint used for the session.</param>
    /// <param name="sdkLevel">The box's API level, 0 if unknown.</param>
    /// <param name="turnOffDebugging">Also switch USB/ADB debugging off (recommended for beginners).</param>
    public async Task<CloseReport> CloseAsync(
        string serial,
        AdbEndpoint endpoint,
        int sdkLevel,
        bool turnOffDebugging,
        CancellationToken cancellationToken = default)
    {
        // Each step is best effort: the connection is expected to drop at some point.
        if (sdkLevel == 0 || sdkLevel >= 30)
        {
            await _adb.ShellAsync(serial, ["settings", "put", "global", "adb_wifi_enabled", "0"], cancellationToken)
                .ConfigureAwait(false);
        }

        if (turnOffDebugging)
        {
            await _adb.ShellAsync(serial, ["settings", "put", "global", "adb_enabled", "0"], cancellationToken)
                .ConfigureAwait(false);
        }
        else
        {
            await _adb.SwitchToUsbAsync(serial, cancellationToken).ConfigureAwait(false);
        }

        await _adb.DisconnectAsync(serial, cancellationToken).ConfigureAwait(false);
        return await VerifyAsync(endpoint, cancellationToken).ConfigureAwait(false);
    }

    /// <summary>Probes the session port and the classic port until both are closed or attempts run out.</summary>
    public async Task<CloseReport> VerifyAsync(AdbEndpoint endpoint, CancellationToken cancellationToken = default)
    {
        var ports = new SortedSet<int> { endpoint.Port, AdbEndpoint.ClassicPort };
        List<int> open = [];
        for (var attempt = 0; attempt < _attempts; attempt++)
        {
            if (attempt > 0)
            {
                await Task.Delay(_retryDelay, cancellationToken).ConfigureAwait(false);
            }

            open = [];
            foreach (var port in ports)
            {
                if (await _probe.IsOpenAsync(endpoint.Address, port, TimeSpan.FromSeconds(1), cancellationToken)
                        .ConfigureAwait(false))
                {
                    open.Add(port);
                }
            }

            if (open.Count == 0)
            {
                return new CloseReport(CloseOutcome.Closed, []);
            }
        }

        return new CloseReport(CloseOutcome.StillOpen, open);
    }
}
