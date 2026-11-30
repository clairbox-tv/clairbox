using Clairbox.Core.Adb;
using Clairbox.Core.Devices;
using Clairbox.Core.Tests.Fakes;

namespace Clairbox.Core.Tests;

public class DeviceProfilerTests
{
    private static readonly IReadOnlySet<string> NoFeatures = new HashSet<string>();

    [Fact]
    public void RecognisesGoogleTv()
    {
        var props = new Dictionary<string, string>
        {
            ["ro.product.manufacturer"] = "Google",
            ["ro.product.model"] = "Chromecast",
            ["ro.build.version.release"] = "14",
            ["ro.build.version.sdk"] = "34",
            ["ro.build.tags"] = "release-keys",
            ["ro.adb.secure"] = "1",
        };
        var packages = new HashSet<string> { DeviceProfiler.GoogleTvLauncher, DeviceProfiler.PlayStore };

        var profile = DeviceProfiler.Build("s", props, packages, NoFeatures, string.Empty,
            "priority=0\ncom.google.android.apps.tv.launcherx/.home.HomeActivity", adbWasAlreadyOpen: false);

        Assert.Equal(DeviceFamily.GoogleTv, profile.Family);
        Assert.Equal(34, profile.SdkLevel);
        Assert.True(profile.SupportsWirelessPairing);
        Assert.True(profile.SupportsPrivateDns);
        Assert.Equal(DeviceProfiler.GoogleTvLauncher, profile.CurrentLauncher);
        Assert.Empty(profile.Suspicions);
        Assert.Equal("Google Chromecast", profile.DisplayName);
    }

    [Fact]
    public void RecognisesFireOsAndNoPrivateDns()
    {
        var props = new Dictionary<string, string>
        {
            ["ro.product.manufacturer"] = "Amazon",
            ["ro.product.model"] = "AFTKA",
            ["ro.build.version.sdk"] = "30",
            ["ro.build.version.fireos"] = "8.1.0.3",
        };

        var profile = DeviceProfiler.Build("s", props, new HashSet<string>(), NoFeatures, string.Empty, string.Empty, false);

        Assert.Equal(DeviceFamily.FireOs, profile.Family);
        Assert.Equal("8.1.0.3", profile.FireOsVersion);
        Assert.False(profile.SupportsPrivateDns);
        Assert.DoesNotContain(SuspicionSignal.NoPlayStore, profile.Suspicions);
        Assert.Null(profile.CurrentLauncher);
    }

    [Theory]
    [InlineData("Fire OS 8.1.8.5 (RS8185/3898)", "8.0", "8.1.8.5")]
    [InlineData("Fire OS 7.7.1.3 (PS7713/4625)", "7.0", "7.7.1.3")]
    [InlineData("", "8.0", "8.0")]
    [InlineData("", "", null)]
    public void ReadsTheFullFireOsVersion(string versionName, string fireOsProp, string? expected)
    {
        Assert.Equal(expected, DeviceProfiler.FireOsVersion(versionName, fireOsProp));
    }

    [Fact]
    public void FireTvStick4KMax2ndGenShowsItsFullVersion()
    {
        var props = new Dictionary<string, string>
        {
            ["ro.product.manufacturer"] = "Amazon",
            ["ro.product.model"] = "AFTKRT",
            ["ro.build.version.sdk"] = "30",
            ["ro.build.version.fireos"] = "8.0",
            ["ro.build.version.name"] = "Fire OS 8.1.8.5 (RS8185/3898)",
        };

        var profile = DeviceProfiler.Build("s", props, new HashSet<string>(), NoFeatures, string.Empty, string.Empty, false);

        Assert.Equal("8.1.8.5", profile.FireOsVersion);
    }

    [Fact]
    public void RecognisesAndroidTvByLeanbackFeature()
    {
        var props = new Dictionary<string, string> { ["ro.build.version.sdk"] = "28" };
        var packages = new HashSet<string> { DeviceProfiler.PlayStore };
        var features = new HashSet<string> { DeviceProfiler.LeanbackFeature };

        var profile = DeviceProfiler.Build("s", props, packages, features, string.Empty, string.Empty, false);

        Assert.Equal(DeviceFamily.AndroidTv, profile.Family);
        Assert.False(profile.SupportsWirelessPairing);
    }

    [Fact]
    public void RaisesSuspicionSignals()
    {
        var props = new Dictionary<string, string>
        {
            ["ro.product.manufacturer"] = "Generic",
            ["ro.build.tags"] = "test-keys",
            ["ro.adb.secure"] = "0",
        };

        var profile = DeviceProfiler.Build("s", props, new HashSet<string>(), NoFeatures, string.Empty, string.Empty, true);

        Assert.Equal(
            new HashSet<SuspicionSignal>
            {
                SuspicionSignal.TestKeys,
                SuspicionSignal.AdbWithoutAuthorization,
                SuspicionSignal.NoPlayStore,
                SuspicionSignal.AdbAlreadyOpen,
            },
            profile.Suspicions);
        Assert.Equal(DeviceFamily.OtherAndroid, profile.Family);
    }

    [Fact]
    public async Task ReadsEverythingThroughReadOnlyCommands()
    {
        var adb = new FakeAdbClient()
            .WithShell("getprop", "[ro.product.model]: [MIBOX3]\n[ro.build.version.sdk]: [28]")
            .WithShell("pm list packages", "package:com.android.vending")
            .WithShell("pm list features", "feature:android.software.leanback")
            .WithShell("df -k /data", "Filesystem 1K-blocks Used Available Use% Mounted\n/dev/x 100 50 50 50% /data");

        var profile = await new DeviceProfiler(adb).ReadAsync("192.168.1.85:5555", adbWasAlreadyOpen: false);

        Assert.Equal("MIBOX3", profile.Model);
        Assert.Equal(DeviceFamily.AndroidTv, profile.Family);
        Assert.Equal(50 * 1024, profile.FreeStorageBytes);
        Assert.All(adb.Calls, call => Assert.DoesNotContain(" put ", call, StringComparison.Ordinal));
    }
}
