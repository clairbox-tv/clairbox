using System.Globalization;
using System.Text.RegularExpressions;
using Clairbox.Cli;

namespace Clairbox.Cli.Tests;

public class CommandLineTests
{
    private static Parsed Parse(params string[] args) => CommandLine.Parse(args);

    private static CliOptions Run(params string[] args) => Assert.IsType<Parsed.Run>(Parse(args)).Options;

    [Fact]
    public void ReadsEveryApplyOption()
    {
        var o = Run("apply", "--box", "192.168.1.85", "--pack", "fewer-ads", "--home", "home-projectivy", "--dns", "dns-adguard",
            "--player", "vlc", "--yes", "--skip-store", "--keep-open", "--keep-debugging", "--adb", "/x/adb");

        Assert.Equal(Command.Apply, o.Command);
        Assert.Equal("192.168.1.85:5555", o.Box!.ToString());
        Assert.Equal("fewer-ads", o.Pack);
        Assert.Equal("home-projectivy", o.Home);
        Assert.Equal("dns-adguard", o.Dns);
        Assert.Equal("vlc", o.Player);
        Assert.True(o.Yes && o.SkipStore && o.KeepOpen && o.KeepDebugging);
        Assert.Equal("/x/adb", o.Adb);
    }

    [Fact]
    public void ProfileTakesKeepOpenAndUndoTakesYes()
    {
        var profile = Run("profile", "--box", "192.168.1.85", "--keep-open", "--keep-debugging");
        Assert.True(profile.KeepOpen && profile.KeepDebugging);

        var undo = Run("undo", "--box", "192.168.1.85", "--yes", "--keep-open");
        Assert.True(undo.Yes && undo.KeepOpen);
    }

    [Fact]
    public void AcceptsEqualsFormAndPort()
    {
        var o = Run("profile", "--box=192.168.1.40:37099");

        Assert.Equal("192.168.1.40:37099", o.Box!.ToString());
    }

    [Fact]
    public void SplitsRecipes()
    {
        var o = Run("apply", "--box", "10.0.0.2", "--recipes", "a, b,,c");

        Assert.Equal(["a", "b", "c"], o.Recipes);
    }

    [Fact]
    public void FindNeedsNoBox() => Assert.Equal(Command.Find, Run("find").Command);

    [Theory]
    [InlineData("--help")]
    [InlineData("-h")]
    [InlineData("help")]
    public void TopLevelHelp(string flag) => Assert.Equal("UsageTop", Assert.IsType<Parsed.Help>(Parse(flag)).Usage.ToString());

    [Theory]
    [InlineData("find", "UsageFind")]
    [InlineData("profile", "UsageProfile")]
    [InlineData("apply", "UsageApply")]
    [InlineData("undo", "UsageUndo")]
    [InlineData("close", "UsageClose")]
    public void EveryCommandHasHelp(string command, string usage)
    {
        // Help wins even when the rest of the line is incomplete.
        Assert.Equal(usage, Assert.IsType<Parsed.Help>(Parse(command, "--help")).Usage.ToString());
        Assert.Equal(usage, Assert.IsType<Parsed.Help>(Parse(command, "--adb", "x", "-h")).Usage.ToString());
    }

    [Fact]
    public void Version() => Assert.IsType<Parsed.Version>(Parse("--version"));

    public static TheoryData<string[], string> Refusals => new()
    {
        { [], "ErrUnknownCommand" },
        { ["frobnicate"], "ErrUnknownCommand" },
        { ["profile"], "ErrMissingBox" },
        { ["undo"], "ErrMissingBox" },
        { ["close"], "ErrMissingBox" },
        { ["apply", "--pack", "essential"], "ErrMissingBox" },
        { ["profile", "--box", "not-an-ip"], "ErrBadBox" },
        { ["profile", "--box", "192.168.1.5:99999"], "ErrBadBox" },
        { ["profile", "--box"], "ErrMissingValue" },
        { ["profile", "--box", "--adb", "x"], "ErrMissingValue" },
        { ["profile", "--box", "1.2.3.4", "--yes"], "ErrUnknownOption" },
        { ["close", "--box", "1.2.3.4", "--keep-open"], "ErrUnknownOption" },
        { ["find", "--box", "1.2.3.4"], "ErrUnknownOption" },
        { ["profile", "--box", "1.2.3.4", "extra"], "ErrUnexpectedArgument" },
        { ["apply", "--box", "1.2.3.4"], "ErrNothingChosen" },
        { ["apply", "--box", "1.2.3.4", "--yes"], "ErrNothingChosen" },
        { ["apply", "--box", "1.2.3.4", "--pack", "essential", "--recipes", "a"], "ErrPackAndRecipes" },
        { ["apply", "--box", "1.2.3.4", "--dns", "dns-adguard", "--dns-host", "dns.quad9.net"], "ErrDnsAndHost" },
        { ["apply", "--box", "1.2.3.4", "--dns-host", "9.9.9.9"], "ErrBadDnsHost" },
        { ["apply", "--box", "1.2.3.4", "--dns-host", "https://dns.quad9.net/dns-query"], "ErrBadDnsHost" },
        { ["apply", "--box", "1.2.3.4", "--dns-host", "dns.quad9.net:853"], "ErrBadDnsHost" },
        { ["apply", "--box", "1.2.3.4", "--dns-host", "a b"], "ErrBadDnsHost" },
    };

    [Theory]
    [MemberData(nameof(Refusals))]
    public void RefusesWrongCommandLines(string[] args, string message) =>
        Assert.Equal(message, Assert.IsType<Parsed.Error>(Parse(args)).Message.ToString());

    [Fact]
    public void AValidDnsHostPasses() =>
        Assert.Equal("dns.quad9.net", Run("apply", "--box", "1.2.3.4", "--dns-host", " DNS.Quad9.net ").DnsHost?.Trim().ToLowerInvariant());

    [Fact]
    public void EveryMessageExistsInBothLanguagesWithTheSamePlaceholders()
    {
        foreach (var key in Texts.Keys)
        {
            var en = Texts.Get(key, false);
            var fr = Texts.Get(key, true);
            Assert.False(string.IsNullOrWhiteSpace(en), $"{key} (en)");
            Assert.False(string.IsNullOrWhiteSpace(fr), $"{key} (fr)");
            Assert.Equal(Placeholders(en), Placeholders(fr));
        }
    }

    private static string Placeholders(string text) =>
        string.Join(',', Regex.Matches(text, @"\{(\d)\}").Select(m => m.Groups[1].Value).Distinct().Order());

    [Theory]
    [InlineData("fr-FR", true)]
    [InlineData("fr", true)]
    [InlineData("en-US", false)]
    [InlineData("de-DE", false)]
    public void FrenchOnlyForFrenchCultures(string culture, bool french) =>
        Assert.Equal(french, Texts.IsFrench(CultureInfo.GetCultureInfo(culture)));

    [Theory]
    [InlineData("fr_FR.UTF-8", true)]
    [InlineData("en_US.UTF-8", false)]
    [InlineData(null, false)]
    public void InvariantCultureFallsBackToTheLocaleVariables(string? lang, bool french) =>
        Assert.Equal(french, Texts.IsFrench(CultureInfo.InvariantCulture, name => name == "LANG" ? lang : null));
}

public class CleanTests
{
    [Theory]
    [InlineData("box\u001b[2Jname", "box [2Jname")]
    [InlineData("evil‮txt.exe", "evil txt.exe")]
    [InlineData("line\r\nnext", "line  next")]
    [InlineData("Mi Box S", "Mi Box S")]
    public void BoxTextLosesControlAndBidiCharacters(string raw, string shown) =>
        Assert.Equal(shown, CliRunner.Clean(raw));
}
