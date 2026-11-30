using System.Net;
using Clairbox.Core.Adb;

namespace Clairbox.Core.Discovery;

/// <summary>Finds boxes with network debugging on the home network (port scan + adb mDNS).</summary>
public sealed class BoxDiscovery
{
    private static readonly TimeSpan ProbeTimeout = TimeSpan.FromMilliseconds(400);
    private const int MaxParallelProbes = 64;

    private readonly IAdbClient _adb;
    private readonly IPortProbe _probe;
    private readonly Func<IReadOnlyList<IPAddress>> _localAddresses;

    public BoxDiscovery(IAdbClient adb, IPortProbe probe, Func<IReadOnlyList<IPAddress>>? localAddresses = null)
    {
        _adb = adb;
        _probe = probe;
        _localAddresses = localAddresses ?? LocalNetworks.CurrentAddresses;
    }

    public async Task<IReadOnlyList<DiscoveredBox>> DiscoverAsync(
        IProgress<double>? progress = null,
        CancellationToken cancellationToken = default)
    {
        var mdnsTask = _adb.ListMdnsServicesAsync(cancellationToken);

        var candidates = _localAddresses()
            .SelectMany(LocalNetworks.NeighboursInSlash24)
            .Distinct()
            .ToList();
        var found = new List<DiscoveredBox>();
        var done = 0;
        using (var gate = new SemaphoreSlim(MaxParallelProbes))
        {
            var probes = candidates.Select(async address =>
            {
                await gate.WaitAsync(cancellationToken).ConfigureAwait(false);
                try
                {
                    if (await _probe.IsOpenAsync(address, AdbEndpoint.ClassicPort, ProbeTimeout, cancellationToken)
                            .ConfigureAwait(false))
                    {
                        lock (found)
                        {
                            found.Add(new DiscoveredBox(
                                new AdbEndpoint(address, AdbEndpoint.ClassicPort),
                                DiscoverySource.PortScan,
                                null));
                        }
                    }
                }
                finally
                {
                    gate.Release();
                    var count = Interlocked.Increment(ref done);
                    progress?.Report(candidates.Count == 0 ? 1 : (double)count / candidates.Count);
                }
            });
            await Task.WhenAll(probes).ConfigureAwait(false);
        }

        foreach (var service in await mdnsTask.ConfigureAwait(false))
        {
            if (service.IsConnectService || service.IsPairingService)
            {
                found.Add(new DiscoveredBox(
                    service.Endpoint,
                    service.IsPairingService ? DiscoverySource.PairingRequested : DiscoverySource.WirelessDebugging,
                    service.InstanceName));
            }
        }

        progress?.Report(1);
        return found
            .OrderBy(box => box.Endpoint.Address.GetAddressBytes()[3])
            .ThenBy(box => box.Source)
            .ToList();
    }
}
