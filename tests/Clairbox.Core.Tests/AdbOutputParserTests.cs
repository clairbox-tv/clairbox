using Clairbox.Core.Adb;

namespace Clairbox.Core.Tests;

public class AdbOutputParserTests
{
    [Fact]
    public void ParsesDevicesWithStatesAndModels()
    {
        const string output = """
            * daemon not running; starting now at tcp:5037
            * daemon started successfully
            List of devices attached
            192.168.1.85:5555      device product:oneday model:MIBOX3 device:once transport_id:1
            192.168.1.40:5555      unauthorized transport_id:2
            adb-XYZ._adb-tls-connect._tcp offline
            """;

        var devices = AdbOutputParser.ParseDevices(output);

        Assert.Equal(3, devices.Count);
        Assert.Equal(new AdbDevice("192.168.1.85:5555", AdbDeviceState.Online, "MIBOX3", "oneday"), devices[0]);
        Assert.Equal(AdbDeviceState.Unauthorized, devices[1].State);
        Assert.Equal(AdbDeviceState.Offline, devices[2].State);
    }

    [Fact]
    public void ParsesMdnsServices()
    {
        const string output = """
            List of discovered mdns services
            adb-1A2B3C-xyz	_adb-tls-connect._tcp	192.168.1.50:37099
            adb-1A2B3C-xyz	_adb-tls-pairing._tcp	192.168.1.50:41235
            garbage line
            """;

        var services = AdbOutputParser.ParseMdnsServices(output);

        Assert.Equal(2, services.Count);
        Assert.True(services[0].IsConnectService);
        Assert.Equal(37099, services[0].Endpoint.Port);
        Assert.True(services[1].IsPairingService);
    }

    [Fact]
    public void ParsesGetprop()
    {
        const string output = "[ro.product.model]: [AFTKA]\r\n[ro.build.version.sdk]: [30]\n[empty]: []\nnot a prop";

        var props = AdbOutputParser.ParseGetprop(output);

        Assert.Equal("AFTKA", props["ro.product.model"]);
        Assert.Equal("30", props["ro.build.version.sdk"]);
        Assert.Equal(string.Empty, props["empty"]);
        Assert.Equal(3, props.Count);
    }

    [Theory]
    [InlineData("connected to 192.168.1.85:5555", true)]
    [InlineData("already connected to 192.168.1.85:5555", true)]
    [InlineData("failed to connect to '192.168.1.85:5555': Connection refused", false)]
    [InlineData("cannot connect to 192.168.1.85:5555: No route to host", false)]
    [InlineData("failed to authenticate to 192.168.1.85:5555\nconnected to 192.168.1.85:5555", false)]
    public void InterpretsConnectOutput(string output, bool expected) =>
        Assert.Equal(expected, AdbOutputParser.IsConnectSuccess(output));

    [Fact]
    public void ReadsAvailableStorage()
    {
        const string output = """
            Filesystem     1K-blocks    Used Available Use% Mounted on
            /dev/block/dm-2  5000000 3000000   2000000  60% /data
            """;

        Assert.Equal(2_000_000, AdbOutputParser.ParseDfAvailableKilobytes(output));
        Assert.Null(AdbOutputParser.ParseDfAvailableKilobytes("df: /data: Permission denied"));
    }

    [Fact]
    public void ReadsPackagesAndFeatures()
    {
        Assert.Equal(
            new HashSet<string> { "com.android.vending", "tv.novafast.ui" },
            AdbOutputParser.ParsePackages("package:com.android.vending\npackage:tv.novafast.ui\n"));
        Assert.Contains(
            "android.software.leanback",
            AdbOutputParser.ParseFeatures("feature:android.software.leanback\nfeature:reqGlEsVersion=0x30002"));
    }
}
