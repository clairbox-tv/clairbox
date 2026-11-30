using System.Net;
using Clairbox.Core.Adb;
using Clairbox.Core.Security;
using Clairbox.Core.Tests.Fakes;

namespace Clairbox.Core.Tests;

public class AdbAccessCloserTests
{
    private static readonly AdbEndpoint Wireless = new(IPAddress.Parse("192.168.1.50"), 37099);

    [Fact]
    public async Task TurnsOffWirelessAndDebuggingThenVerifiesClosed()
    {
        var adb = new FakeAdbClient();
        var probe = new FakePortProbe((_, _, _) => false);
        var closer = new AdbAccessCloser(adb, probe, TimeSpan.Zero);

        var report = await closer.CloseAsync("192.168.1.50:37099", Wireless, sdkLevel: 34, turnOffDebugging: true);

        Assert.Equal(CloseOutcome.Closed, report.Outcome);
        Assert.Equal(
            new[]
            {
                "shell settings put global adb_wifi_enabled 0",
                "shell settings put global adb_enabled 0",
                "disconnect 192.168.1.50:37099",
            },
            adb.Calls);
        Assert.Equal(2, probe.Calls); // session port + 5555, closed at the first attempt
    }

    [Fact]
    public async Task UsesUsbModeWhenDebuggingStaysOnAndSkipsWifiSettingBeforeAndroid11()
    {
        var adb = new FakeAdbClient();
        var closer = new AdbAccessCloser(adb, new FakePortProbe((_, _, _) => false), TimeSpan.Zero);
        var classic = new AdbEndpoint(IPAddress.Parse("192.168.1.85"), 5555);

        await closer.CloseAsync("192.168.1.85:5555", classic, sdkLevel: 28, turnOffDebugging: false);

        Assert.Equal(new[] { "usb", "disconnect 192.168.1.85:5555" }, adb.Calls);
    }

    [Fact]
    public async Task WaitsForThePortToClose()
    {
        // Port 5555 still answers for the first two attempts (adbd restarting), then closes.
        var probe = new FakePortProbe((_, port, call) => port == 5555 && call <= 4);
        var closer = new AdbAccessCloser(new FakeAdbClient(), probe, TimeSpan.Zero);

        var report = await closer.VerifyAsync(Wireless);

        Assert.Equal(CloseOutcome.Closed, report.Outcome);
    }

    [Fact]
    public async Task ReportsStillOpenPorts()
    {
        var probe = new FakePortProbe((_, port, _) => port == 5555);
        var closer = new AdbAccessCloser(new FakeAdbClient(), probe, TimeSpan.Zero, attempts: 3);

        var report = await closer.VerifyAsync(Wireless);

        Assert.Equal(CloseOutcome.StillOpen, report.Outcome);
        Assert.Equal(new[] { 5555 }, report.OpenPorts);
    }
}
