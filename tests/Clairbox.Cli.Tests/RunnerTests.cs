using System.Net;
using Clairbox.Cli;
using Clairbox.Core.Adb;
using Clairbox.Core.Apks;
using Clairbox.Core.Catalog;
using Clairbox.Core.Discovery;
using Clairbox.Core.Processes;
using Clairbox.Core.Recipes;
using Clairbox.Core.Setup;

namespace Clairbox.Cli.Tests;

/// <summary>A box on the other end of a fake adb: it keeps its settings, answers getprop and a ping, and records every call.</summary>
internal sealed class FakeBox : IAdbClient
{
    public List<string> Calls { get; } = [];

    public Dictionary<string, string> Settings { get; } = new(StringComparer.Ordinal);

    public bool ConnectOk { get; set; } = true;

    public AdbDeviceState State { get; set; } = AdbDeviceState.Online;

    public IReadOnlyList<MdnsService> Mdns { get; set; } = [];

    /// <summary>Called with the shell command text before it is answered; may throw or cancel.</summary>
    public Action<string>? OnShell { get; set; }

    public Task<bool> StartServerAsync(CancellationToken cancellationToken = default) => Task.FromResult(true);

    public Task<AdbCommandOutcome> ConnectAsync(AdbEndpoint endpoint, CancellationToken cancellationToken = default)
    {
        Calls.Add($"connect {endpoint}");
        return Task.FromResult(new AdbCommandOutcome(ConnectOk, ConnectOk ? "connected" : "failed to connect"));
    }

    public Task<AdbCommandOutcome> PairAsync(AdbEndpoint endpoint, string pairingCode, CancellationToken cancellationToken = default) =>
        Task.FromResult(new AdbCommandOutcome(false, "no"));

    public Task DisconnectAsync(string serial, CancellationToken cancellationToken = default)
    {
        Calls.Add($"disconnect {serial}");
        return Task.CompletedTask;
    }

    public Task<IReadOnlyList<AdbDevice>> ListDevicesAsync(CancellationToken cancellationToken = default) =>
        Task.FromResult<IReadOnlyList<AdbDevice>>([new AdbDevice("192.168.1.85:5555", State, null, null)]);

    public Task<IReadOnlyList<MdnsService>> ListMdnsServicesAsync(CancellationToken cancellationToken = default) => Task.FromResult(Mdns);

    public Task<ProcessResult> ShellAsync(string serial, IReadOnlyList<ShellToken> command, CancellationToken cancellationToken = default)
    {
        var text = string.Join(' ', command.Select(t => t.Value));
        Calls.Add("shell " + text);
        OnShell?.Invoke(text);
        var output = string.Empty;
        var parts = text.Split(' ');
        if (text == "getprop")
        {
            output = "[ro.build.version.sdk]: [30]\n[ro.build.version.release]: [11]\n[ro.product.model]: [TestBox]\n[ro.product.manufacturer]: [Acme]\n[ro.product.device]: [testbox]";
        }
        else if (text == "settings get secure android_id")
        {
            output = "abcd1234";
        }
        else if (parts is ["settings", "get", var ns1, var key1])
        {
            output = Settings.TryGetValue(ns1 + "/" + key1, out var value) ? value : "null";
        }
        else if (parts is ["settings", "put", var ns2, var key2, var val2])
        {
            Settings[ns2 + "/" + key2] = val2;
        }
        else if (parts is ["settings", "delete", var ns3, var key3])
        {
            Settings.Remove(ns3 + "/" + key3);
        }
        else if (parts[0] == "ping")
        {
            output = "64 bytes from 1.2.3.4";
        }

        return Task.FromResult(new ProcessResult(0, output, string.Empty, false));
    }

    public Task<ProcessResult> InstallAsync(string serial, string apkPath, CancellationToken cancellationToken = default) =>
        Task.FromResult(new ProcessResult(0, "Success", string.Empty, false));

    public Task<ProcessResult> SwitchToUsbAsync(string serial, CancellationToken cancellationToken = default)
    {
        Calls.Add("usb");
        return Task.FromResult(new ProcessResult(0, string.Empty, string.Empty, false));
    }
}

internal sealed class StubProbe(bool open) : IPortProbe
{
    public Task<bool> IsOpenAsync(IPAddress address, int port, TimeSpan timeout, CancellationToken cancellationToken = default) => Task.FromResult(open);
}

internal sealed class NoApks : IApkSource
{
    public Task<string> FetchAsync(CatalogApp app, CancellationToken cancellationToken = default) => throw new IOException("no network in tests");
}

public sealed class RunnerTests : IDisposable
{
    private const string Box = "192.168.1.85";
    private readonly string _data = Path.Combine(Path.GetTempPath(), "clairbox-cli-tests-" + Guid.NewGuid().ToString("N"));
    private readonly FakeBox _box = new();
    private readonly MemoryJournalStore _journal = new();
    private readonly StringWriter _out = new();
    private readonly StringWriter _err = new();
    private int _adbRequests;

    public void Dispose()
    {
        if (Directory.Exists(_data))
        {
            Directory.Delete(_data, recursive: true);
        }
    }

    private CliContext Context(string input = "", bool redirected = true, bool french = false, bool portOpen = false) => new()
    {
        Out = _out,
        Err = _err,
        In = new StringReader(input),
        InputRedirected = redirected,
        French = french,
        CreateAdb = (_, _) =>
        {
            _adbRequests++;
            return Task.FromResult(new AdbHandle(_box, null));
        },
        Probe = new StubProbe(portOpen),
        Journal = _journal,
        Apks = new NoApks(),
        LoadCatalog = () => EmbeddedCatalog.Load(_data),
        AcceptTimeout = TimeSpan.FromMilliseconds(150),
        PollInterval = TimeSpan.FromMilliseconds(10),
        CloseRetryDelay = TimeSpan.Zero,
        InternetRetryDelay = TimeSpan.Zero,
    };

    private static Task<int> Run(CliContext ctx, CancellationToken ct, params string[] args) => CliRunner.RunAsync(args, ctx, ct);

    private bool Closed => _box.Calls.Contains("shell settings put global adb_enabled 0")
                          && _box.Calls.Contains("shell settings put global adb_wifi_enabled 0")
                          && _box.Calls.Contains($"disconnect {Box}:5555");

    [Fact]
    public async Task ApplyWithoutYesAndWithoutATerminalIsRefusedBeforeTouchingTheBox()
    {
        var code = await Run(Context(redirected: true), default, "apply", "--box", Box, "--dns-host", "dns.quad9.net");

        Assert.Equal(ExitCodes.Usage, code);
        Assert.Equal(0, _adbRequests);
        Assert.Empty(_box.Calls);
        Assert.Contains("--yes", _err.ToString(), StringComparison.Ordinal);
    }

    [Theory]
    [InlineData("--pack", "nope")]
    [InlineData("--recipes", "debloat-nope")]
    [InlineData("--home", "nope")]
    [InlineData("--dns", "nope")]
    [InlineData("--player", "nope")]
    public async Task ApplyRefusesAnIdTheCatalogDoesNotHave(string option, string id)
    {
        var code = await Run(Context(), default, "apply", "--box", Box, option, id, "--yes");

        Assert.Equal(ExitCodes.Usage, code);
        Assert.Empty(_box.Calls);
    }

    [Fact]
    public async Task ApplyAppliesClosesAndJournals()
    {
        var code = await Run(Context(), default, "apply", "--box", Box, "--dns-host", "dns.quad9.net", "--yes");

        Assert.Equal(ExitCodes.Ok, code);
        Assert.Equal("dns.quad9.net", _box.Settings["global/private_dns_specifier"]);
        Assert.Equal("hostname", _box.Settings["global/private_dns_mode"]);
        Assert.True(Closed, string.Join('\n', _box.Calls));
        Assert.Equal(2, _journal.Read("abcd1234").Count(e => e.Status == JournalStatus.Done));
    }

    [Fact]
    public async Task ApplyThenUndoRestoresTheBoxAndClosesAgain()
    {
        _box.Settings["global/private_dns_mode"] = "opportunistic";
        await Run(Context(), default, "apply", "--box", Box, "--dns-host", "dns.quad9.net", "--yes");
        _box.Calls.Clear();

        var code = await Run(Context(), default, "undo", "--box", Box, "--yes");

        Assert.Equal(ExitCodes.Ok, code);
        Assert.Equal("opportunistic", _box.Settings["global/private_dns_mode"]);
        Assert.False(_box.Settings.ContainsKey("global/private_dns_specifier"));
        Assert.True(Closed);
        Assert.Empty(new RecipeEngine(_box, _journal, new NoApks()).ActiveChanges("abcd1234"));
    }

    [Fact]
    public async Task UndoUsesTheJournalOfTheDesktopApp()
    {
        // An entry the desktop app would have written for this box (same id: its android_id).
        _box.Settings["global/private_dns_mode"] = "hostname";
        _journal.Append("abcd1234", new JournalEntry("1", DateTimeOffset.UtcNow, "dns-adguard", "Set private_dns_mode to hostname",
            new RestoreSettingUndo("global", "private_dns_mode", "opportunistic"), JournalStatus.Done));

        var code = await Run(Context(), default, "undo", "--box", Box, "--yes");

        Assert.Equal(ExitCodes.Ok, code);
        Assert.Equal("opportunistic", _box.Settings["global/private_dns_mode"]);
    }

    [Fact]
    public async Task ApplyAsksAndStopsOnNo()
    {
        var code = await Run(Context(input: "n\n", redirected: false), default, "apply", "--box", Box, "--dns-host", "dns.quad9.net");

        Assert.Equal(ExitCodes.NotConfirmed, code);
        Assert.False(_box.Settings.ContainsKey("global/private_dns_specifier"));
        Assert.True(Closed);
    }

    [Theory]
    [InlineData(false, "y")]
    [InlineData(true, "o")]
    [InlineData(true, "oui")]
    public async Task ApplyAsksAndGoesOnOnYes(bool french, string answer)
    {
        var code = await Run(Context(input: answer + "\n", redirected: false, french: french), default, "apply", "--box", Box, "--dns-host", "dns.quad9.net");

        Assert.Equal(ExitCodes.Ok, code);
        Assert.Equal("dns.quad9.net", _box.Settings["global/private_dns_specifier"]);
    }

    [Fact]
    public async Task ApplyTreatsAnEmptyAnswerOrAClosedInputAsNo()
    {
        Assert.Equal(ExitCodes.NotConfirmed, await Run(Context(input: "\n", redirected: false), default, "apply", "--box", Box, "--dns-host", "dns.quad9.net"));
        Assert.Equal(ExitCodes.NotConfirmed, await Run(Context(input: string.Empty, redirected: false), default, "apply", "--box", Box, "--dns-host", "dns.quad9.net"));
        Assert.False(_box.Settings.ContainsKey("global/private_dns_specifier"));
    }

    [Fact]
    public async Task CtrlCDuringApplyStillClosesAccess()
    {
        using var cts = new CancellationTokenSource();
        _box.OnShell = text =>
        {
            if (text.StartsWith("settings put global private_dns_specifier", StringComparison.Ordinal))
            {
                cts.Cancel();
            }
        };

        var code = await Run(Context(), cts.Token, "apply", "--box", Box, "--dns-host", "dns.quad9.net", "--yes");

        Assert.Equal(ExitCodes.Interrupted, code);
        Assert.True(Closed, string.Join('\n', _box.Calls));
    }

    [Fact]
    public async Task AnErrorDuringApplyStillClosesAccess()
    {
        _box.OnShell = text =>
        {
            if (text.StartsWith("ping", StringComparison.Ordinal))
            {
                throw new InvalidOperationException("boom");
            }
        };

        var code = await Run(Context(), default, "apply", "--box", Box, "--dns-host", "dns.quad9.net", "--yes");

        Assert.Equal(ExitCodes.Unexpected, code);
        Assert.True(Closed);
        Assert.Contains("boom", _err.ToString(), StringComparison.Ordinal);
    }

    [Fact]
    public async Task KeepOpenLeavesAccessOpenAndSaysSo()
    {
        var code = await Run(Context(), default, "apply", "--box", Box, "--dns-host", "dns.quad9.net", "--yes", "--keep-open");

        Assert.Equal(ExitCodes.Ok, code);
        Assert.DoesNotContain("shell settings put global adb_wifi_enabled 0", _box.Calls);
        Assert.Contains("clairbox close", _out.ToString(), StringComparison.Ordinal);
    }

    [Fact]
    public async Task KeepDebuggingSwitchesToUsbInsteadOfTurningDebuggingOff()
    {
        await Run(Context(), default, "undo", "--box", Box, "--yes", "--keep-debugging");

        Assert.Contains("usb", _box.Calls);
        Assert.DoesNotContain("shell settings put global adb_enabled 0", _box.Calls);
    }

    [Fact]
    public async Task ReportsAccessStillOpenWithItsOwnExitCode()
    {
        var code = await Run(Context(portOpen: true), default, "undo", "--box", Box, "--yes");

        Assert.Equal(ExitCodes.AccessStillOpen, code);
        Assert.Contains("5555", _err.ToString(), StringComparison.Ordinal);
    }

    [Fact]
    public async Task NotAcceptedOnTheTvTimesOutAndDisconnectsWithoutChangingAnything()
    {
        _box.State = AdbDeviceState.Unauthorized;

        var code = await Run(Context(), default, "apply", "--box", Box, "--dns-host", "dns.quad9.net", "--yes");

        Assert.Equal(ExitCodes.CannotConnect, code);
        Assert.Contains($"disconnect {Box}:5555", _box.Calls);
        Assert.DoesNotContain(_box.Calls, call => call.StartsWith("shell", StringComparison.Ordinal));
        Assert.Contains("TV", _out.ToString(), StringComparison.Ordinal);
    }

    [Fact]
    public async Task FailedConnectionIsExitFour()
    {
        _box.ConnectOk = false;

        Assert.Equal(ExitCodes.CannotConnect, await Run(Context(), default, "profile", "--box", Box));
    }

    [Fact]
    public async Task ProfileShowsTheBoxAndClosesAccess()
    {
        var code = await Run(Context(), default, "profile", "--box", Box);

        Assert.Equal(ExitCodes.Ok, code);
        Assert.Contains("Acme TestBox", _out.ToString(), StringComparison.Ordinal);
        Assert.True(Closed, string.Join('\n', _box.Calls));

        // Only the closing steps write on the box: nothing of the user's settings is changed.
        Assert.All(
            _box.Calls.Where(call => call.Contains(" put ", StringComparison.Ordinal)),
            call => Assert.Matches("adb_(wifi_)?enabled 0$", call));
    }

    [Fact]
    public async Task ProfileWithKeepOpenLeavesAccessOpenAndSaysSo()
    {
        var code = await Run(Context(), default, "profile", "--box", Box, "--keep-open");

        Assert.Equal(ExitCodes.Ok, code);
        Assert.DoesNotContain(_box.Calls, call => call.Contains(" put ", StringComparison.Ordinal));
        Assert.Contains("clairbox close", _out.ToString(), StringComparison.Ordinal);
    }

    [Fact]
    public async Task ProfileWithKeepOpenStillClosesAfterAnError()
    {
        _box.OnShell = text =>
        {
            if (text == "getprop")
            {
                throw new InvalidOperationException("boom");
            }
        };

        var code = await Run(Context(), default, "profile", "--box", Box, "--keep-open");

        Assert.Equal(ExitCodes.Unexpected, code);
        Assert.True(Closed, string.Join('\n', _box.Calls));
        Assert.Contains("--keep-open", _err.ToString(), StringComparison.Ordinal);
    }

    [Fact]
    public async Task KeepOpenIsIgnoredAfterAFailedApply()
    {
        _box.OnShell = text =>
        {
            if (text.StartsWith("ping", StringComparison.Ordinal))
            {
                throw new InvalidOperationException("boom");
            }
        };

        var code = await Run(Context(), default, "apply", "--box", Box, "--dns-host", "dns.quad9.net", "--yes", "--keep-open");

        Assert.Equal(ExitCodes.Unexpected, code);
        Assert.True(Closed, string.Join('\n', _box.Calls));
        Assert.Contains("--keep-open", _err.ToString(), StringComparison.Ordinal);
    }

    [Fact]
    public async Task KeepOpenIsIgnoredAfterCtrlC()
    {
        using var cts = new CancellationTokenSource();
        _box.OnShell = text =>
        {
            if (text.StartsWith("settings put global private_dns_specifier", StringComparison.Ordinal))
            {
                cts.Cancel();
            }
        };

        var code = await Run(Context(), cts.Token, "apply", "--box", Box, "--dns-host", "dns.quad9.net", "--yes", "--keep-open");

        Assert.Equal(ExitCodes.Interrupted, code);
        Assert.True(Closed, string.Join('\n', _box.Calls));
    }

    [Fact]
    public async Task KeepOpenIsIgnoredWhenTheApplyIsNotConfirmed()
    {
        var code = await Run(Context(input: "n\n", redirected: false), default, "apply", "--box", Box, "--dns-host", "dns.quad9.net", "--keep-open");

        Assert.Equal(ExitCodes.NotConfirmed, code);
        Assert.True(Closed);
    }

    [Fact]
    public async Task UndoWithKeepOpenAfterASuccessLeavesAccessOpen()
    {
        _box.Settings["global/private_dns_mode"] = "opportunistic";
        await Run(Context(), default, "apply", "--box", Box, "--dns-host", "dns.quad9.net", "--yes");
        _box.Calls.Clear();

        var code = await Run(Context(), default, "undo", "--box", Box, "--yes", "--keep-open");

        Assert.Equal(ExitCodes.Ok, code);
        Assert.DoesNotContain("shell settings put global adb_enabled 0", _box.Calls);
    }

    [Fact]
    public async Task UndoWithoutYesAndWithoutATerminalIsRefusedBeforeTouchingTheBox()
    {
        var code = await Run(Context(redirected: true), default, "undo", "--box", Box);

        Assert.Equal(ExitCodes.Usage, code);
        Assert.Equal(0, _adbRequests);
        Assert.Empty(_box.Calls);
        Assert.Contains("--yes", _err.ToString(), StringComparison.Ordinal);
    }

    [Fact]
    public async Task UndoShowsWhatItPutsBackAndStopsOnNo()
    {
        _box.Settings["global/private_dns_mode"] = "opportunistic";
        await Run(Context(), default, "apply", "--box", Box, "--dns-host", "dns.quad9.net", "--yes");
        _out.GetStringBuilder().Clear();

        var code = await Run(Context(input: "n\n", redirected: false), default, "undo", "--box", Box);

        Assert.Equal(ExitCodes.NotConfirmed, code);
        Assert.Equal("dns.quad9.net", _box.Settings["global/private_dns_specifier"]);
        var output = _out.ToString();
        Assert.Contains("2 change(s) to put back", output, StringComparison.Ordinal);
        Assert.Contains($"{CustomPrivateDns.RecipeId} (2)", output, StringComparison.Ordinal);
        Assert.Contains("[y/N]", output, StringComparison.Ordinal);
        Assert.True(Closed);
    }

    [Fact]
    public async Task UndoAsksAndGoesOnOnYes()
    {
        _box.Settings["global/private_dns_mode"] = "opportunistic";
        await Run(Context(), default, "apply", "--box", Box, "--dns-host", "dns.quad9.net", "--yes");

        var code = await Run(Context(input: "y\n", redirected: false), default, "undo", "--box", Box);

        Assert.Equal(ExitCodes.Ok, code);
        Assert.Equal("opportunistic", _box.Settings["global/private_dns_mode"]);
    }

    [Fact]
    public async Task CloseClosesAndVerifies()
    {
        Assert.Equal(ExitCodes.Ok, await Run(Context(), default, "close", "--box", Box));
        Assert.True(Closed);
    }

    [Fact]
    public async Task CloseOnABoxThatDoesNotAnswerIsFineWhenThePortIsClosed()
    {
        _box.ConnectOk = false;

        Assert.Equal(ExitCodes.Ok, await Run(Context(), default, "close", "--box", Box));
    }

    [Fact]
    public async Task CloseOnABoxThatRefusesButStaysOpenFails()
    {
        _box.ConnectOk = false;

        Assert.Equal(ExitCodes.CannotConnect, await Run(Context(portOpen: true), default, "close", "--box", Box));
    }

    [Fact]
    public async Task FindListsWirelessBoxesAndReportsNone()
    {
        Assert.Equal(ExitCodes.NothingFound, await Run(Context(), default, "find"));

        _box.Mdns = [new MdnsService("adb-1", "_adb-tls-connect._tcp", new AdbEndpoint(IPAddress.Parse("192.168.1.50"), 37099))];
        Assert.Equal(ExitCodes.Ok, await Run(Context(), default, "find"));
        Assert.Contains("192.168.1.50:37099", _out.ToString(), StringComparison.Ordinal);
    }

    [Fact]
    public async Task AdbThatCannotBeFoundIsExitThree()
    {
        var ctx = Context();
        var broken = new CliContext
        {
            Out = ctx.Out, Err = ctx.Err, In = ctx.In, InputRedirected = true, French = false,
            CreateAdb = (_, _) => Task.FromResult(new AdbHandle(null, "offline")),
            Probe = ctx.Probe, Journal = ctx.Journal, Apks = ctx.Apks, LoadCatalog = ctx.LoadCatalog,
        };

        Assert.Equal(ExitCodes.AdbUnavailable, await Run(broken, default, "find"));
    }

    [Fact]
    public async Task HelpAndVersionNeedNothing()
    {
        Assert.Equal(ExitCodes.Ok, await Run(Context(), default, "--help"));
        Assert.Equal(ExitCodes.Ok, await Run(Context(french: true), default, "apply", "--help"));
        Assert.Equal(ExitCodes.Usage, await Run(Context(), default, "bogus"));
        Assert.Equal(0, _adbRequests);
        Assert.Contains("--keep-open", _out.ToString(), StringComparison.Ordinal);
        Assert.Contains("clairbox <commande>".Split(' ')[0], _out.ToString(), StringComparison.Ordinal);
    }
}
