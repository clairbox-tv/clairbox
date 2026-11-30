using System.Net;
using Clairbox.Core.Adb;
using Clairbox.Core.Discovery;
using Clairbox.Core.Tests.Fakes;

namespace Clairbox.Core.Tests;

public class BoxDiscoveryTests
{
    [Fact]
    public async Task CombinesPortScanAndMdns()
    {
        var adb = new FakeAdbClient
        {
            MdnsServices =
            [
                new MdnsService("adb-1", "_adb-tls-connect._tcp", new AdbEndpoint(IPAddress.Parse("192.168.1.50"), 37099)),
                new MdnsService("adb-2", "_adb-tls-pairing._tcp", new AdbEndpoint(IPAddress.Parse("192.168.1.60"), 41000)),
                new MdnsService("other", "_adb._tcp", new AdbEndpoint(IPAddress.Parse("192.168.1.70"), 5555)),
            ],
        };
        var probe = new FakePortProbe((address, _, _) => address.Equals(IPAddress.Parse("192.168.1.85")));
        var discovery = new BoxDiscovery(adb, probe, () => [IPAddress.Parse("192.168.1.10")]);
        var reports = new List<double>();

        var boxes = await discovery.DiscoverAsync(new SynchronousProgress(reports));

        Assert.Equal(253, probe.Calls); // the /24 minus the PC itself
        Assert.Equal(3, boxes.Count);
        Assert.Equal(DiscoverySource.WirelessDebugging, boxes[0].Source);
        Assert.Equal(DiscoverySource.PairingRequested, boxes[1].Source);
        Assert.Equal(new AdbEndpoint(IPAddress.Parse("192.168.1.85"), 5555), boxes[2].Endpoint);
        Assert.Equal(1, reports[^1]);
    }

    [Theory]
    [InlineData("192.168.1.10", true)]
    [InlineData("10.1.2.3", true)]
    [InlineData("172.16.0.1", true)]
    [InlineData("172.32.0.1", false)]
    [InlineData("8.8.8.8", false)]
    [InlineData("100.64.0.1", false)]
    public void ScansOnlyPrivateNetworks(string address, bool expected) =>
        Assert.Equal(expected, LocalNetworks.IsPrivate(IPAddress.Parse(address)));

    private sealed class SynchronousProgress(List<double> values) : IProgress<double>
    {
        public void Report(double value)
        {
            lock (values)
            {
                values.Add(value);
            }
        }
    }
}
