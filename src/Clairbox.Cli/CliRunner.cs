using System.ComponentModel;

using Clairbox.Core.Adb;
using Clairbox.Core.Catalog;
using Clairbox.Core.Devices;
using Clairbox.Core.Discovery;
using Clairbox.Core.Recipes;
using Clairbox.Core.Security;
using Clairbox.Core.Setup;

namespace Clairbox.Cli;

/// <summary>A command that already told the user what went wrong and only needs to leave with this code.</summary>
internal sealed class ExitException : Exception
{
    public ExitException(int code) => Code = code;

    public ExitException()
    {
    }

    public ExitException(string message)
        : base(message)
    {
    }

    public ExitException(string message, Exception innerException)
        : base(message, innerException)
    {
    }

    public int Code { get; }
}

/// <summary>
/// The commands. Same steps as the desktop app, with the same Core pieces: <see cref="DeviceProfiler"/>,
/// <see cref="SetupPlanner"/>, <see cref="RecipeEngine"/> (journal first, then the change) and <see cref="AdbAccessCloser"/>.
/// A session that connected to a box is always closed at the end, whatever happened (rule 3).
/// </summary>
internal sealed class CliRunner(CliContext ctx)
{
    private sealed record Session(IAdbClient Adb, string Serial, AdbEndpoint Endpoint)
    {
        public bool Accepted { get; set; }

        public int SdkLevel { get; set; }
    }

    private Session? _session;

    public static async Task<int> RunAsync(IReadOnlyList<string> args, CliContext ctx, CancellationToken ct)
    {
        switch (CommandLine.Parse(args))
        {
            case Parsed.Help help:
                await ctx.Out.WriteLineAsync(Texts.Get(help.Usage, ctx.French)).ConfigureAwait(false);
                return ExitCodes.Ok;
            case Parsed.Version:
                await ctx.Out.WriteLineAsync("clairbox " + VersionText()).ConfigureAwait(false);
                return ExitCodes.Ok;
            case Parsed.Error error:
                await ctx.Err.WriteLineAsync(Texts.Format(error.Message, ctx.French, error.Args)).ConfigureAwait(false);
                await ctx.Err.WriteLineAsync().ConfigureAwait(false);
                await ctx.Err.WriteLineAsync(Texts.Get(error.Usage, ctx.French)).ConfigureAwait(false);
                return ExitCodes.Usage;
            case Parsed.Run run:
                return await new CliRunner(ctx).ExecuteAsync(run.Options, ct).ConfigureAwait(false);
            default:
                return ExitCodes.Unexpected;
        }
    }

    internal static string VersionText()
    {
        var version = typeof(CliRunner).Assembly
            .GetCustomAttributes(typeof(System.Reflection.AssemblyInformationalVersionAttribute), false)
            .OfType<System.Reflection.AssemblyInformationalVersionAttribute>()
            .FirstOrDefault()?.InformationalVersion ?? "0";
        var plus = version.IndexOf('+', StringComparison.Ordinal);
        return plus > 0 ? version[..plus] : version;
    }

    private async Task<int> ExecuteAsync(CliOptions options, CancellationToken ct)
    {
        var code = ExitCodes.Ok;
        try
        {
            code = options.Command switch
            {
                Command.Find => await FindAsync(options, ct).ConfigureAwait(false),
                Command.Profile => await ProfileAsync(options, ct).ConfigureAwait(false),
                Command.Apply => await ApplyAsync(options, ct).ConfigureAwait(false),
                Command.Undo => await UndoAsync(options, ct).ConfigureAwait(false),
                _ => await CloseCommandAsync(options, ct).ConfigureAwait(false),
            };
        }
        catch (ExitException exit)
        {
            code = exit.Code;
        }
        catch (OperationCanceledException)
        {
            await Err(T.Interrupted).ConfigureAwait(false);
            code = ExitCodes.Interrupted;
        }
        catch (Exception ex)
        {
            await Err(T.Unexpected, ex.Message).ConfigureAwait(false);
            code = ExitCodes.Unexpected;
        }

        // Rule 3: whatever happened above (error, Ctrl+C), a session that reached the box is closed before leaving.
        // --keep-open is honoured only after a complete success; otherwise access is closed anyway, and the user is told.
        if (_session is not null)
        {
            var keepOpen = options.KeepOpen && code == ExitCodes.Ok;
            if (options.KeepOpen && !keepOpen)
            {
                await Err(T.KeepOpenIgnored).ConfigureAwait(false);
            }

            var closed = await EndSessionAsync(keepOpen, options.KeepDebugging).ConfigureAwait(false);
            if (!closed)
            {
                code = ExitCodes.AccessStillOpen;
            }
        }

        return code;
    }

    // ---------------------------------------------------------------- output

    private Task Say(T key, params object[] args) => WriteSafelyAsync(ctx.Out, Texts.Format(key, ctx.French, CleanArgs(args)));

    private Task Err(T key, params object[] args) => WriteSafelyAsync(ctx.Err, Texts.Format(key, ctx.French, CleanArgs(args)));

    /// <summary>
    /// A message that cannot be written (terminal closed after SIGHUP, broken pipe) must never stop the closing of
    /// network access, which writes messages on its way.
    /// </summary>
    private static async Task WriteSafelyAsync(TextWriter writer, string line)
    {
        try
        {
            await writer.WriteLineAsync(line).ConfigureAwait(false);
        }
        catch (Exception ex) when (ex is IOException or ObjectDisposedException)
        {
            // Nobody to read it any more.
        }
    }

    private static object[] CleanArgs(object[] args) =>
        args.Select(arg => arg is string text ? Clean(text) : arg).ToArray();

    /// <summary>
    /// Text that comes from the network or the box (mDNS names, getprop values, adb output) is printed without control
    /// or bidi characters, so that it cannot send escape sequences to the terminal or disguise itself.
    /// </summary>
    internal static string Clean(string text)
    {
        if (!text.Any(NeedsCleaning))
        {
            return text;
        }

        return string.Concat(text.Select(c => NeedsCleaning(c) ? ' ' : c));
    }

    private static bool NeedsCleaning(char c) =>
        char.IsControl(c) || c is >= '‪' and <= '‮' or >= '⁦' and <= '⁩' or '‎' or '‏' or '؜';

    // ---------------------------------------------------------------- adb and connection

    private async Task<IAdbClient> PrepareAdbAsync(string? adbPath, CancellationToken ct)
    {
        var handle = await ctx.CreateAdb(adbPath, ct).ConfigureAwait(false);
        if (handle.Client is null)
        {
            await Err(T.ErrAdbUnavailable, handle.Error ?? string.Empty).ConfigureAwait(false);
            throw new ExitException(ExitCodes.AdbUnavailable);
        }

        bool started;
        try
        {
            started = await handle.Client.StartServerAsync(ct).ConfigureAwait(false);
        }
        catch (Win32Exception ex)
        {
            await Err(T.ErrAdbMissingFile, ex.Message).ConfigureAwait(false);
            throw new ExitException(ExitCodes.AdbUnavailable);
        }

        if (!started)
        {
            await Err(T.ErrAdbMissingFile, adbPath ?? "adb").ConfigureAwait(false);
            throw new ExitException(ExitCodes.AdbUnavailable);
        }

        return handle.Client;
    }

    /// <summary>
    /// Connects, then waits for the user to accept this computer on the TV. Returns null only when the box does not answer
    /// at all and <paramref name="tolerateUnreachable"/> is set (closing a box that is already closed).
    /// </summary>
    private async Task<Session?> ConnectAsync(IAdbClient adb, AdbEndpoint endpoint, bool tolerateUnreachable, CancellationToken ct)
    {
        await Say(T.Connecting, endpoint.ToString()).ConfigureAwait(false);
        var outcome = await adb.ConnectAsync(endpoint, ct).ConfigureAwait(false);
        if (!outcome.Succeeded)
        {
            if (tolerateUnreachable)
            {
                return null;
            }

            await Err(T.ConnectFailed, endpoint.ToString(), outcome.Output.Trim()).ConfigureAwait(false);
            throw new ExitException(ExitCodes.CannotConnect);
        }

        var session = new Session(adb, endpoint.ToString(), endpoint);
        _session = session;
        if (await StateAsync(session, ct).ConfigureAwait(false) != AdbDeviceState.Online)
        {
            await Say(T.AcceptOnTv, (int)ctx.AcceptTimeout.TotalSeconds).ConfigureAwait(false);
            var clock = System.Diagnostics.Stopwatch.StartNew();
            var lastReminder = TimeSpan.Zero;
            var accepted = false;
            while (clock.Elapsed < ctx.AcceptTimeout)
            {
                await Task.Delay(ctx.PollInterval, ct).ConfigureAwait(false);
                var state = await StateAsync(session, ct).ConfigureAwait(false);
                if (state == AdbDeviceState.Online)
                {
                    accepted = true;
                    break;
                }

                if (state is AdbDeviceState.Offline or AdbDeviceState.Other)
                {
                    // The TV dropped the link while the dialog was open: connect again so that it asks again.
                    await adb.ConnectAsync(endpoint, ct).ConfigureAwait(false);
                }

                if (clock.Elapsed - lastReminder >= TimeSpan.FromSeconds(15))
                {
                    lastReminder = clock.Elapsed;
                    await Say(T.WaitingAccept).ConfigureAwait(false);
                }
            }

            if (!accepted)
            {
                await Err(T.NotAccepted).ConfigureAwait(false);
                throw new ExitException(ExitCodes.CannotConnect);
            }
        }

        session.Accepted = true;
        await Say(T.Connected, endpoint.ToString()).ConfigureAwait(false);
        return session;
    }

    private static async Task<AdbDeviceState?> StateAsync(Session session, CancellationToken ct) =>
        (await session.Adb.ListDevicesAsync(ct).ConfigureAwait(false)).FirstOrDefault(d => d.Serial == session.Serial)?.State;

    /// <summary>
    /// Ends the session with the usual closing steps (and never with the caller's cancelled token: Ctrl+C must not stop
    /// the closing). True when nothing answers on the box's ports any more, or when the user asked to keep it open.
    /// </summary>
    private async Task<bool> EndSessionAsync(bool keepOpen, bool keepDebugging)
    {
        var session = _session!;
        _session = null;
        if (keepOpen)
        {
            await Say(T.KeptOpen, session.Endpoint.ToString()).ConfigureAwait(false);
            return true;
        }

        await Say(T.Closing).ConfigureAwait(false);
        try
        {
            if (!session.Accepted)
            {
                // The TV never accepted: there is nothing to switch off on the box, only to disconnect.
                await session.Adb.DisconnectAsync(session.Serial, CancellationToken.None).ConfigureAwait(false);
                return true;
            }

            var closer = new AdbAccessCloser(session.Adb, ctx.Probe, ctx.CloseRetryDelay);
            var report = await closer.CloseAsync(session.Serial, session.Endpoint, session.SdkLevel, !keepDebugging)
                .ConfigureAwait(false);
            if (report.Outcome == CloseOutcome.Closed)
            {
                await Say(T.Closed).ConfigureAwait(false);
                return true;
            }

            await Err(T.StillOpen, string.Join(", ", report.OpenPorts)).ConfigureAwait(false);
            return false;
        }
        catch (Exception ex) when (ex is Win32Exception or IOException or InvalidOperationException or OperationCanceledException)
        {
            await Err(T.Unexpected, ex.Message).ConfigureAwait(false);
            return false;
        }
    }

    // ---------------------------------------------------------------- find

    private async Task<int> FindAsync(CliOptions options, CancellationToken ct)
    {
        var adb = await PrepareAdbAsync(options.Adb, ct).ConfigureAwait(false);
        await Say(T.Scanning).ConfigureAwait(false);
        var boxes = await new BoxDiscovery(adb, ctx.Probe).DiscoverAsync(null, ct).ConfigureAwait(false);
        if (boxes.Count == 0)
        {
            await Say(T.FoundNone).ConfigureAwait(false);
            return ExitCodes.NothingFound;
        }

        await Say(T.FoundCount, boxes.Count).ConfigureAwait(false);
        foreach (var box in boxes)
        {
            var kind = Texts.Get(
                box.Source switch
                {
                    DiscoverySource.PairingRequested => T.FoundPairing,
                    DiscoverySource.WirelessDebugging => T.FoundWireless,
                    _ => T.FoundPort,
                },
                ctx.French);
            await ctx.Out.WriteLineAsync($"  {box.Endpoint,-22} {kind}{(box.Name is null ? string.Empty : " [" + Clean(box.Name) + "]")}")
                .ConfigureAwait(false);
        }

        return ExitCodes.Ok;
    }

    // ---------------------------------------------------------------- profile

    private async Task<(DeviceProfile Profile, string DeviceId, Session Session)> ReadBoxAsync(CliOptions options, IAdbClient adb, CancellationToken ct)
    {
        var endpoint = options.Box!;
        // Was network ADB open before we touched the box? (weak sign of a tampered box, as in the desktop app)
        var wasOpen = endpoint.Port == AdbEndpoint.ClassicPort
                      && await ctx.Probe.IsOpenAsync(endpoint.Address, endpoint.Port, TimeSpan.FromSeconds(1), ct).ConfigureAwait(false);
        var session = (await ConnectAsync(adb, endpoint, false, ct).ConfigureAwait(false))!;
        var profile = await new DeviceProfiler(adb).ReadAsync(session.Serial, wasOpen, ct).ConfigureAwait(false);
        session.SdkLevel = profile.SdkLevel;
        var deviceId = await DeviceIdentity.ResolveAsync(adb, session.Serial, ct).ConfigureAwait(false);
        return (profile, deviceId, session);
    }

    private async Task<int> ProfileAsync(CliOptions options, CancellationToken ct)
    {
        var catalog = LoadCatalogOrNull();
        if (catalog is null)
        {
            return ExitCodes.Unexpected;
        }

        // Changes none of the user's settings; network access is closed at the end like every session (rule 3), unless
        // --keep-open after a success (ExecuteAsync).
        var adb = await PrepareAdbAsync(options.Adb, ct).ConfigureAwait(false);
        var (profile, _, _) = await ReadBoxAsync(options, adb, ct).ConfigureAwait(false);
        await Say(T.ProfileModel, profile.DisplayName, profile.Device, profile.AndroidVersion, profile.SdkLevel).ConfigureAwait(false);
        await Say(T.ProfileFamily, profile.Family + (profile.FireOsVersion is null ? string.Empty : " " + profile.FireOsVersion)).ConfigureAwait(false);
        await Say(T.ProfileHome, profile.CurrentLauncher ?? "?").ConfigureAwait(false);
        await Say(T.ProfilePrivateDns, profile.SupportsPrivateDns.ToString().ToLowerInvariant()).ConfigureAwait(false);
        var lists = SetupPlanner.MatchingLists(catalog.Document, profile);
        await Say(
            T.ProfileLists,
            lists.Count == 0
                ? Texts.Get(T.ProfileNone, ctx.French)
                : string.Join(", ", lists.Select(list => $"{list.Id} ({list.Steps.Count})"))).ConfigureAwait(false);
        if (profile.Suspicions.Count > 0)
        {
            var signals = profile.Suspicions.Select(signal => Texts.Get(
                signal switch
                {
                    SuspicionSignal.TestKeys => T.SuspicionTestKeys,
                    SuspicionSignal.AdbWithoutAuthorization => T.SuspicionAdbSecure,
                    SuspicionSignal.NoPlayStore => T.SuspicionNoPlayStore,
                    _ => T.SuspicionAdbOpen,
                },
                ctx.French));
            await Say(T.ProfileSuspicion, string.Join("; ", signals)).ConfigureAwait(false);
        }

        return ExitCodes.Ok;
    }

    // ---------------------------------------------------------------- apply

    private async Task<int> ApplyAsync(CliOptions options, CancellationToken ct)
    {
        var loaded = LoadCatalogOrNull();
        if (loaded is null)
        {
            return ExitCodes.Unexpected;
        }

        var catalog = loaded.Document;
        if (!loaded.IsSigned)
        {
            await Err(T.PreviewCatalog).ConfigureAwait(false);
        }

        if (await CheckChoicesAsync(options, catalog).ConfigureAwait(false) is { } refused)
        {
            return refused;
        }

        // No guessing without a person to ask: refused before anything is sent to the box.
        if (!options.Yes && ctx.InputRedirected)
        {
            await Err(T.ErrNeedYes).ConfigureAwait(false);
            return ExitCodes.Usage;
        }

        var adb = await PrepareAdbAsync(options.Adb, ct).ConfigureAwait(false);
        var (profile, deviceId, session) = await ReadBoxAsync(options, adb, ct).ConfigureAwait(false);
        var selection = new SetupSelection(
            options.Pack,
            options.Pack is null ? options.Recipes : null,
            options.Home,
            options.Player,
            options.DnsHost is null ? options.Dns : CustomPrivateDns.RecipeId,
            PrivateDnsHost.Normalize(options.DnsHost));
        var plan = SetupPlanner.Plan(catalog, profile, selection.ToChoices(catalog));
        await ShowPlanAsync(catalog, profile, plan).ConfigureAwait(false);
        if (plan.IsEmpty)
        {
            return ExitCodes.Ok;
        }

        if (!options.Yes && !await ConfirmAsync(T.Confirm, ct).ConfigureAwait(false))
        {
            await Say(T.Declined).ConfigureAwait(false);
            return ExitCodes.NotConfirmed;
        }

        var engine = new RecipeEngine(adb, ctx.Journal, ctx.Apks) { InternetRetryDelay = ctx.InternetRetryDelay };
        var failed = await RunPlanAsync(options, catalog, profile, deviceId, plan, engine, ct).ConfigureAwait(false);
        if (failed)
        {
            await Err(T.RunStopped).ConfigureAwait(false);
            await Err(T.KeepChanges, session.Endpoint.ToString()).ConfigureAwait(false);
            return ExitCodes.ApplyFailed;
        }

        await Say(T.RunDone).ConfigureAwait(false);
        return ExitCodes.Ok;
    }

    private LoadedCatalog? _loaded;

    private LoadedCatalog? LoadCatalogOrNull()
    {
        try
        {
            return _loaded ??= ctx.LoadCatalog();
        }
        catch (CatalogException ex)
        {
            ctx.Err.WriteLine(Texts.Format(T.ErrCatalog, ctx.French, ex.Message));
            return null;
        }
    }

    /// <summary>Checks every id against the catalog (before connecting). Returns an exit code when something is unknown.</summary>
    private async Task<int?> CheckChoicesAsync(CliOptions options, CatalogDocument catalog)
    {
        async Task<bool> Known(string kind, string? id, IEnumerable<string> ids)
        {
            var list = ids.ToList();
            if (id is null || list.Contains(id, StringComparer.Ordinal))
            {
                return true;
            }

            await Err(T.ErrUnknownChoice, kind, id, string.Join(", ", list)).ConfigureAwait(false);
            return false;
        }

        var ok = await Known("pack", options.Pack, catalog.AllPacks.Select(p => p.Id)).ConfigureAwait(false);
        foreach (var recipe in options.Recipes ?? [])
        {
            ok &= await Known("recipe", recipe, catalog.PlainRecipes.Select(r => r.Id)).ConfigureAwait(false);
        }

        ok &= await Known("home", options.Home, catalog.HomeRecipes.Select(r => r.Id)).ConfigureAwait(false);
        ok &= await Known("dns", options.Dns, catalog.DnsRecipes.Select(r => r.Id)).ConfigureAwait(false);
        ok &= await Known("player", options.Player, catalog.Players.Select(a => a.Id)).ConfigureAwait(false);
        return ok ? null : ExitCodes.Usage;
    }

    private async Task ShowPlanAsync(CatalogDocument catalog, DeviceProfile profile, SetupPlan plan)
    {
        await Say(T.PlanTitle, profile.DisplayName).ConfigureAwait(false);
        if (plan.IsEmpty)
        {
            await Say(T.PlanEmpty).ConfigureAwait(false);
        }

        var disables = plan.Steps.Count(step => step.Step is DisablePackageStep);
        if (disables > 0)
        {
            await ctx.Out.WriteLineAsync("  * " + Texts.Format(T.PlanDisableMany, ctx.French, disables)).ConfigureAwait(false);
        }

        // The DNS host line already says the encrypted DNS is turned on, so the mode step is not listed again.
        var hasDnsHost = plan.Steps.Any(step => step.Step is SetSettingStep { Key: "private_dns_specifier" });
        foreach (var planned in plan.Steps
                     .Where(step => step.Step is not DisablePackageStep)
                     .Where(step => !(hasDnsHost && step.Step is SetSettingStep { Key: "private_dns_mode" })))
        {
            await ctx.Out.WriteLineAsync("  * " + Describe(catalog, planned.Step)).ConfigureAwait(false);
        }

        if (plan.Warnings.Contains(PlanWarning.LowStorage))
        {
            await Say(T.WarnLowStorage).ConfigureAwait(false);
        }

        if (plan.Warnings.Contains(PlanWarning.StepsLeftOut))
        {
            await Say(T.WarnLeftOut).ConfigureAwait(false);
        }

        if (plan.Warnings.Contains(PlanWarning.NoModelList))
        {
            await Say(T.WarnNoModelList).ConfigureAwait(false);
        }
    }

    private string Describe(CatalogDocument catalog, RecipeStep step) => step switch
    {
        OpenAppStep open when catalog.FindApp(open.AppId) is { } opened => Texts.Format(T.PlanOpenApp, ctx.French, opened.Name),
        InstallAppStep install when catalog.FindApp(install.AppId) is { } app => Texts.Format(
            app.Install.Method == InstallMethods.Apk ? T.PlanInstallApk : T.PlanInstallStore, ctx.French, app.Name),
        DisablePackageStep disable => Texts.Format(T.PlanDisable, ctx.French, disable.Package),
        SetSettingStep { Key: "private_dns_specifier" } setting => Texts.Format(T.PlanDnsHost, ctx.French, setting.Value),
        SetSettingStep { Key: "private_dns_mode" } => Texts.Get(T.PlanDnsMode, ctx.French),
        SetSettingStep setting => Texts.Format(T.PlanSetting, ctx.French, setting.Key, setting.Value),
        CheckInternetStep => Texts.Get(T.PlanCheckInternet, ctx.French),
        _ => step.ToString() ?? string.Empty,
    };

    private async Task<bool> ConfirmAsync(T question, CancellationToken ct)
    {
        await ctx.Out.WriteAsync(Texts.Get(question, ctx.French)).ConfigureAwait(false);
        var answer = (await ReadLineAsync(ct).ConfigureAwait(false))?.Trim().ToLowerInvariant();
        return answer is { Length: > 0 } && Texts.Get(T.ConfirmYes, ctx.French).Split('|').Contains(answer);
    }

    /// <summary>Reads a line without blocking Ctrl+C: on cancel, the read is abandoned (the process is leaving).</summary>
    private async Task<string?> ReadLineAsync(CancellationToken ct) =>
        await Task.Run(ctx.In.ReadLine, CancellationToken.None).WaitAsync(ct).ConfigureAwait(false);

    /// <summary>Runs the plan like the desktop app. True when a step failed (the run stops there).</summary>
    private async Task<bool> RunPlanAsync(
        CliOptions options,
        CatalogDocument catalog,
        DeviceProfile profile,
        string deviceId,
        SetupPlan plan,
        RecipeEngine engine,
        CancellationToken ct)
    {
        await Say(T.Running).ConfigureAwait(false);
        var disabledApplied = 0;
        var disabledKept = 0;

        async Task FlushDisablesAsync()
        {
            if (disabledApplied + disabledKept > 0)
            {
                await Say(T.ResultDisabled, disabledApplied, disabledKept).ConfigureAwait(false);
                disabledApplied = 0;
                disabledKept = 0;
            }
        }

        foreach (var planned in plan.Steps)
        {
            var result = await engine.ApplyStepAsync(profile, deviceId, catalog, planned.RecipeId, planned.Step, ct).ConfigureAwait(false);
            if (planned.Step is DisablePackageStep && result.Outcome != StepOutcome.Failed)
            {
                if (result.Outcome == StepOutcome.Applied)
                {
                    disabledApplied++;
                }
                else
                {
                    disabledKept++;
                }

                continue;
            }

            await FlushDisablesAsync().ConfigureAwait(false);
            if (result.Failure == StepFailure.NoInternet)
            {
                // The private DNS cut the connection: put the previous setting back and go on.
                await engine.UndoRecipeAsync(profile.Serial, deviceId, planned.RecipeId, ct).ConfigureAwait(false);
                await Say(T.DnsUndone).ConfigureAwait(false);
                continue;
            }

            if (planned.Step is OpenAppStep open)
            {
                var name = catalog.FindApp(open.AppId)?.Name ?? string.Empty;
                if (result.Outcome == StepOutcome.Applied)
                {
                    await Say(T.ResultOpened, name).ConfigureAwait(false);
                }
                else if (result.Failure != StepFailure.None)
                {
                    await Say(T.ResultOpenFailed, name).ConfigureAwait(false);
                }

                continue;
            }

            switch (result.Outcome)
            {
                case StepOutcome.WaitingForUser:
                    var app = planned.Step is InstallAppStep install ? catalog.FindApp(install.AppId) : null;
                    if (app is not null)
                    {
                        await WaitForStoreInstallAsync(options, engine, profile, deviceId, planned.RecipeId, app, ct).ConfigureAwait(false);
                    }

                    break;
                case StepOutcome.Failed:
                    await Err(T.ResultFailed, Describe(catalog, planned.Step), FailureText(result)).ConfigureAwait(false);
                    return true;
                case StepOutcome.Skipped:
                    await Say(T.ResultSkipped, Describe(catalog, planned.Step)).ConfigureAwait(false);
                    break;
                default:
                    await Say(T.ResultApplied, Describe(catalog, planned.Step)).ConfigureAwait(false);
                    break;
            }
        }

        await FlushDisablesAsync().ConfigureAwait(false);
        return false;
    }

    private async Task WaitForStoreInstallAsync(
        CliOptions options,
        RecipeEngine engine,
        DeviceProfile profile,
        string deviceId,
        string recipeId,
        CatalogApp app,
        CancellationToken ct)
    {
        if (options.SkipStore)
        {
            await Say(T.ResultPassed, app.Name).ConfigureAwait(false);
            return;
        }

        while (true)
        {
            await ctx.Out.WriteAsync(Texts.Format(T.WaitingStore, ctx.French, app.Name)).ConfigureAwait(false);
            var line = await ReadLineAsync(ct).ConfigureAwait(false);

            // No more input (a closed pipe) or "s": move on without this app.
            if (line is null || line.Trim().ToLowerInvariant() is "s" or "skip" or "passer")
            {
                await Say(T.ResultPassed, app.Name).ConfigureAwait(false);
                return;
            }

            if (await engine.ConfirmStoreInstallAsync(profile, deviceId, recipeId, app, ct).ConfigureAwait(false))
            {
                await Say(T.ResultInstalled, app.Name).ConfigureAwait(false);
                return;
            }

            await Say(T.NotInstalledYet, app.Name).ConfigureAwait(false);
        }
    }

    private string FailureText(StepResult result) => result.Failure switch
    {
        StepFailure.FileNotVerified => Texts.Get(T.FailFileNotVerified, ctx.French),
        StepFailure.Download => Texts.Get(T.FailDownload, ctx.French),
        StepFailure.Protected => Texts.Get(T.FailProtected, ctx.French),
        StepFailure.NotAllowed => Texts.Get(T.FailNotAllowed, ctx.French),
        StepFailure.NotInThisStore => Texts.Get(T.FailNotInStore, ctx.French),
        StepFailure.NoStoreOnBox => Texts.Get(T.FailNoStoreOnBox, ctx.French),
        _ => Texts.Format(T.FailRefused, ctx.French, result.Detail.Trim()),
    };

    // ---------------------------------------------------------------- undo

    private async Task<int> UndoAsync(CliOptions options, CancellationToken ct)
    {
        // Like apply: no undo without a person to confirm it, refused before anything is sent to the box.
        if (!options.Yes && ctx.InputRedirected)
        {
            await Err(T.ErrNeedYesUndo).ConfigureAwait(false);
            return ExitCodes.Usage;
        }

        var adb = await PrepareAdbAsync(options.Adb, ct).ConfigureAwait(false);
        var (profile, deviceId, _) = await ReadBoxAsync(options, adb, ct).ConfigureAwait(false);
        var engine = new RecipeEngine(adb, ctx.Journal, ctx.Apks);
        var changes = engine.ActiveChanges(deviceId);
        if (changes.Count == 0)
        {
            await Say(T.UndoNothing).ConfigureAwait(false);
            return ExitCodes.Ok;
        }

        // What will be put back: the count, then one line per recipe (newest first) with its number of changes.
        await Say(T.UndoTitle, profile.DisplayName).ConfigureAwait(false);
        await Say(T.UndoCount, changes.Count).ConfigureAwait(false);
        foreach (var group in changes.Reverse().GroupBy(entry => entry.RecipeId, StringComparer.Ordinal))
        {
            await WriteSafelyAsync(ctx.Out, $"  * {Clean(group.Key)} ({group.Count()})").ConfigureAwait(false);
        }

        if (!options.Yes && !await ConfirmAsync(T.UndoConfirm, ct).ConfigureAwait(false))
        {
            await Say(T.UndoDeclined).ConfigureAwait(false);
            return ExitCodes.NotConfirmed;
        }

        var report = await engine.RollbackAsync(profile.Serial, deviceId, ct).ConfigureAwait(false);
        await Say(T.UndoDone, report.Undone).ConfigureAwait(false);
        foreach (var failure in report.Failures)
        {
            await Err(T.UndoFailed, failure).ConfigureAwait(false);
        }

        return report.Succeeded ? ExitCodes.Ok : ExitCodes.UndoIncomplete;
    }

    // ---------------------------------------------------------------- close

    private async Task<int> CloseCommandAsync(CliOptions options, CancellationToken ct)
    {
        var adb = await PrepareAdbAsync(options.Adb, ct).ConfigureAwait(false);
        var endpoint = options.Box!;
        var session = await ConnectAsync(adb, endpoint, true, ct).ConfigureAwait(false);
        if (session is null)
        {
            // Not reachable: either already closed (good), or just not there. Check from here, as the closer does.
            var report = await new AdbAccessCloser(adb, ctx.Probe, ctx.CloseRetryDelay).VerifyAsync(endpoint, CancellationToken.None).ConfigureAwait(false);
            if (report.Outcome == CloseOutcome.Closed)
            {
                await Say(T.AlreadyClosed).ConfigureAwait(false);
                return ExitCodes.Ok;
            }

            await Err(T.StillOpen, string.Join(", ", report.OpenPorts)).ConfigureAwait(false);
            return ExitCodes.CannotConnect;
        }

        return await EndSessionAsync(false, options.KeepDebugging).ConfigureAwait(false) ? ExitCodes.Ok : ExitCodes.AccessStillOpen;
    }
}
