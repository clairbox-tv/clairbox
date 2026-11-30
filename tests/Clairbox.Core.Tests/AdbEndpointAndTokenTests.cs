using Clairbox.Core.Adb;

namespace Clairbox.Core.Tests;

public class AdbEndpointAndTokenTests
{
    [Theory]
    [InlineData("192.168.1.85", "192.168.1.85:5555")]
    [InlineData(" 192.168.1.85:37099 ", "192.168.1.85:37099")]
    [InlineData("10.0.0.2:5555", "10.0.0.2:5555")]
    public void ParsesValidEndpoints(string input, string expected)
    {
        Assert.True(AdbEndpoint.TryParse(input, out var endpoint));
        Assert.Equal(expected, endpoint!.ToString());
    }

    [Theory]
    [InlineData("")]
    [InlineData("box.local")]
    [InlineData("192.168.1")]
    [InlineData("192.168.1.85:0")]
    [InlineData("192.168.1.85:70000")]
    [InlineData("192.168.1.85:55a")]
    [InlineData("::1")]
    public void RejectsInvalidEndpoints(string input) => Assert.False(AdbEndpoint.TryParse(input, out _));

    [Theory]
    [InlineData("settings")]
    [InlineData("adb_wifi_enabled")]
    [InlineData("com.google.android.apps.tv.launcherx/.MainActivity")]
    [InlineData("192.168.1.85:5555")]
    public void AcceptsSafeTokens(string token) => Assert.True(ShellToken.IsSafe(token));

    [Theory]
    [InlineData("")]
    [InlineData("a b")]
    [InlineData("rm;reboot")]
    [InlineData("x&&y")]
    [InlineData("$(id)")]
    [InlineData("`id`")]
    [InlineData("a|b")]
    [InlineData("a>b")]
    [InlineData("'quoted'")]
    [InlineData("a\nb")]
    [InlineData("abc\n")]
    public void RejectsUnsafeTokens(string token)
    {
        Assert.False(ShellToken.IsSafe(token));
        Assert.Throws<ArgumentException>(() => ShellToken.From(token));
    }
}
