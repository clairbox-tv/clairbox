using System.Globalization;
using System.Text;
using Clairbox.Core.Adb;
using Clairbox.Core.Apks;
using Clairbox.Core.Catalog;
using Clairbox.Core.Devices;
using Clairbox.Core.Recipes;
using Clairbox.Core.Setup;

namespace Clairbox.Core.Diagnostics;

/// <summary>How a device test runs.</summary>
/// <param name="Choices">What would be chosen in the wizard.</param>
/// <param name="ForceDns">Also try the private DNS where Clairbox does not offer it (Fire TV): to measure, not to ship.</param>
/// <param name="Reboot">Restart the box after the changes and check that they held.</param>
/// <param name="Keep">Leave the changes on the box instead of undoing everything at the end.</param>
public sealed record DeviceCheckOptions(SetupChoices Choices, bool ForceDns = false, bool Reboot = false, bool Keep = false);

public sealed record CheckLine(bool Ok, string Text);

public sealed record DeviceCheckReport(DeviceProfile Profile, SetupPlan Plan, IReadOnlyList<CheckLine> Lines)
{
    public bool Passed => Lines.All(line => line.Ok);

    public string ToMarkdown(DateTimeOffset when)
    {
        var text = new StringBuilder();
        text.AppendLine(CultureInfo.InvariantCulture, $"# Clairbox device check: {Profile.DisplayName}");
        text.AppendLine();
        text.AppendLine(CultureInfo.InvariantCulture, $"- Date: {when:yyyy-MM-dd HH:mm} UTC");
        text.AppendLine(CultureInfo.InvariantCulture, $"- Box: {Profile.DisplayName} (`{Profile.Device}`), {Profile.Family}, Android {Profile.AndroidVersion} (API {Profile.SdkLevel}){(Profile.FireOsVersion is null ? string.Empty : ", Fire OS " + Profile.FireOsVersion)}");
        text.AppendLine(CultureInfo.InvariantCulture, $"- Home: `{Profile.CurrentLauncher ?? "unknown"}`");
        text.AppendLine(CultureInfo.InvariantCulture, $"- Model lists: {(Plan.ModelLists.Count == 0 ? "none" : string.Join(", ", Plan.ModelLists.Select(list => list.Id)))}");
        text.AppendLine(CultureInfo.InvariantCulture, $"- Planned steps: {Plan.Steps.Count}; warnings: {(Plan.Warnings.Count == 0 ? "none" : string.Join(", ", Plan.Warnings))}");
        text.AppendLine(CultureInfo.InvariantCulture, $"- Result: **{(Passed ? "PASS" : "FAIL")}**");
        text.AppendLine();
        foreach (var line in Lines)
        {
            text.AppendLine(CultureInfo.InvariantCulture, $"- {(line.Ok ? "OK" : "FAIL")} {line.Text}");
        }

        return text.ToString();
    }
}

/// <summary>
/// The lot 5 device test: plans like the wizard, applies, checks that each change is really on the box, optionally
/// restarts it, checks that a private DNS is really used, then undoes everything and checks that the box is back to
/// where it started. Store installs are opened and left to the tester.
/// </summary>
public sealed partial class DeviceCheck(IAdbClient adb, IJournalStore journal, IApkSource apks, TimeProvider? clock = null)
{
    private readonly TimeProvider _clock = clock ?? TimeProvider.System;

    /// <summary>Pause between Internet checks after a DNS change (shortened in tests).</summary>
    public TimeSpan InternetRetryDelay { get; init; } = TimeSpan.FromSeconds(3);

    public async Task<DeviceCheckReport> RunAsync(
        string serial,
        CatalogDocument catalog,
        DeviceCheckOptions options,
        Func<CancellationToken, Task<bool>>? reboot = null,
        IProgress<CheckLine>? progress = null,
        CancellationToken cancellationToken = default)
    {
        var lines = new List<CheckLine>();
        void Line(bool ok, string text)
        {
            var line = new CheckLine(ok, text);
            lines.Add(line);
            progress?.Report(line);
        }

        var profile = await new DeviceProfiler(adb).ReadAsync(serial, false, cancellationToken).ConfigureAwait(false);
        var deviceId = await DeviceIdentity.ResolveAsync(adb, serial, cancellationToken).ConfigureAwait(false);
        var engine = new RecipeEngine(adb, journal, apks, _clock) { InternetRetryDelay = InternetRetryDelay };

        var plan = SetupPlanner.Plan(catalog, profile, options.Choices with { DnsRecipe = null });
        var steps = plan.Steps.ToList();
        var dnsRecipe = SetupPlanner.ResolveDnsRecipe(catalog, options.Choices);
        if (options.Choices.DnsRecipe is not null && dnsRecipe is null)
        {
            Line(false, $"DNS {options.Choices.DnsRecipe} is unknown or its host name is not valid");
        }
        var dnsProfile = profile;
        if (dnsRecipe is not null)
        {
            if (profile.SupportsPrivateDns || (options.ForceDns && profile.SdkLevel >= 28))
            {
                // Forced on Fire OS: the engine is told it is plain Android so that it sends the setting.
                dnsProfile = profile.SupportsPrivateDns ? profile : profile with { Family = DeviceFamily.AndroidTv };
                steps.AddRange(dnsRecipe.Steps.Select(step => new PlannedStep(dnsRecipe.Id, step)));
            }
            else
            {
                Line(false, $"DNS {dnsRecipe.Id} not offered on this box (use --force-dns to measure)");
                dnsRecipe = null;
            }
        }

        plan = plan with { Steps = steps };
        if (engine.ActiveChanges(deviceId).Count > 0)
        {
            Line(false, "This box still has changes from an earlier run: run `undo` first.");
            return new DeviceCheckReport(profile, plan, lines);
        }

        var watched = BoxSnapshot.DefaultSettings
            .Concat(steps.Select(step => step.Step).OfType<SetSettingStep>().Select(step => new WatchedSetting(step.Namespace, step.Key)))
            .Distinct()
            .ToList();
        var before = await BoxSnapshot.TakeAsync(adb, serial, watched, cancellationToken).ConfigureAwait(false);
        var specifier = dnsRecipe?.Steps.OfType<SetSettingStep>().FirstOrDefault(step => step.Key == "private_dns_specifier")?.Value;
        string? testDomain = null;
        DnsProbeResult? baseline = null;
        if (specifier is not null && DnsProbe.TestDomains.TryGetValue(specifier, out var candidates))
        {
            baseline = await DnsProbe.BaselineAsync(adb, serial, candidates, cancellationToken).ConfigureAwait(false);
            testDomain = baseline.Domain;
            Line(true, $"DNS before: {testDomain} -> {Describe(baseline)}");
        }
        else if (specifier is not null)
        {
            // A provider we have no blocked test name for (a custom host name): only its state and the Internet check.
            Line(true, $"DNS {specifier}: no test name known, checking the Private DNS state and the Internet only");
        }

        // Apply, as the wizard does, step by step.
        var applied = new List<RecipeStep>();
        var dnsUndone = false;
        foreach (var planned in steps)
        {
            var stepProfile = planned.RecipeId == dnsRecipe?.Id ? dnsProfile : profile;
            var result = await engine.ApplyStepAsync(stepProfile, deviceId, catalog, planned.RecipeId, planned.Step, cancellationToken).ConfigureAwait(false);
            switch (result.Outcome)
            {
                case StepOutcome.Applied:
                    applied.Add(planned.Step);
                    if (planned.Step is not DisablePackageStep)
                    {
                        Line(true, $"{planned.RecipeId}: {result.Detail}");
                    }

                    break;
                case StepOutcome.Skipped:
                    if (planned.Step is not DisablePackageStep || result.Failure != StepFailure.None)
                    {
                        Line(true, $"{planned.RecipeId}: skipped, {result.Detail}{(result.Failure == StepFailure.None ? string.Empty : $" ({result.Failure})")}");
                    }

                    break;
                case StepOutcome.WaitingForUser:
                    Line(true, $"{planned.RecipeId}: store page opened for {result.Detail} (not installed by the test)");
                    await adb.ShellAsync(serial, ["input", "keyevent", "KEYCODE_HOME"], cancellationToken).ConfigureAwait(false);
                    break;
                default:
                    if (result.Failure == StepFailure.NoInternet && dnsRecipe is not null)
                    {
                        var undo = await engine.UndoRecipeAsync(serial, deviceId, dnsRecipe.Id, cancellationToken).ConfigureAwait(false);
                        dnsUndone = true;
                        Line(false, $"{planned.RecipeId}: no Internet after the DNS change, put back ({(undo.Succeeded ? "ok" : "failed")})");
                    }
                    else
                    {
                        Line(false, $"{planned.RecipeId}: {Describe(planned.Step)} failed: {result.Failure} {result.Detail}".TrimEnd());
                    }

                    break;
            }
        }

        var disables = applied.OfType<DisablePackageStep>().Count();
        Line(true, $"Disabled {disables} of {steps.Count(step => step.Step is DisablePackageStep)} listed apps");

        await VerifyAsync(serial, applied, dnsUndone, "after the run", Line, cancellationToken).ConfigureAwait(false);
        if (testDomain is not null && !dnsUndone)
        {
            await ProbeAsync(serial, testDomain, baseline, "after the run", Line, cancellationToken).ConfigureAwait(false);
        }
        else if (specifier is not null && !dnsUndone)
        {
            await ReportStateAsync(serial, "after the run", Line, cancellationToken).ConfigureAwait(false);
        }

        if (options.Reboot)
        {
            if (reboot is null || !await reboot(cancellationToken).ConfigureAwait(false))
            {
                Line(false, "The box did not come back after the restart");
                return new DeviceCheckReport(profile, plan, lines);
            }

            var clock = await adb.ShellAsync(serial, ["date", "-u"], cancellationToken).ConfigureAwait(false);
            Line(true, $"Box clock after restart: {clock.StandardOutput.Trim()}");
            var home = await new DeviceProfiler(adb).ReadAsync(serial, false, cancellationToken).ConfigureAwait(false);
            Line(home.CurrentLauncher is not null, $"Home after restart: {home.CurrentLauncher ?? "none"}");
            await VerifyAsync(serial, applied, dnsUndone, "after the restart", Line, cancellationToken).ConfigureAwait(false);
            if (testDomain is not null && !dnsUndone)
            {
                await ProbeAsync(serial, testDomain, baseline, "after the restart", Line, cancellationToken).ConfigureAwait(false);
            }
            else if (specifier is not null && !dnsUndone)
            {
                await ReportStateAsync(serial, "after the restart", Line, cancellationToken).ConfigureAwait(false);
            }
        }

        if (options.Keep)
        {
            Line(true, "Changes kept on the box (run `undo` to put everything back)");
            return new DeviceCheckReport(profile, plan, lines);
        }

        var rollback = await engine.RollbackAsync(serial, deviceId, cancellationToken).ConfigureAwait(false);
        Line(rollback.Succeeded, $"Undo everything: {rollback.Undone} changes put back{(rollback.Succeeded ? string.Empty : ", failed: " + string.Join("; ", rollback.Failures))}");
        var after = await BoxSnapshot.TakeAsync(adb, serial, watched, cancellationToken).ConfigureAwait(false);
        var differences = after.DifferencesFrom(before);
        Line(differences.Count == 0, differences.Count == 0 ? "Box is back to its starting state" : "Not back to the start: " + string.Join("; ", differences));
        return new DeviceCheckReport(profile, plan, lines);
    }

    /// <summary>Puts back everything an interrupted run left on the box.</summary>
    public async Task<RollbackReport> UndoAsync(string serial, CancellationToken cancellationToken = default)
    {
        var deviceId = await DeviceIdentity.ResolveAsync(adb, serial, cancellationToken).ConfigureAwait(false);
        return await new RecipeEngine(adb, journal, apks, _clock).RollbackAsync(serial, deviceId, cancellationToken).ConfigureAwait(false);
    }

    private async Task VerifyAsync(string serial, List<RecipeStep> applied, bool dnsUndone, string when, Action<bool, string> line, CancellationToken ct)
    {
        var disabled = AdbOutputParser.ParsePackages(
            (await adb.ShellAsync(serial, ["pm", "list", "packages", "-d"], ct).ConfigureAwait(false)).StandardOutput);
        var missing = applied.OfType<DisablePackageStep>().Select(step => step.Package).Where(p => !disabled.Contains(p)).ToList();
        if (applied.OfType<DisablePackageStep>().Any())
        {
            line(missing.Count == 0, missing.Count == 0 ? $"All disabled apps still off {when}" : $"Back on {when}: {string.Join(", ", missing)}");
        }

        foreach (var setting in applied.OfType<SetSettingStep>())
        {
            if (dnsUndone && setting.Key.StartsWith("private_dns", StringComparison.Ordinal))
            {
                continue;
            }

            var value = await BoxSnapshot.ReadSettingAsync(adb, serial, new WatchedSetting(setting.Namespace, setting.Key), ct).ConfigureAwait(false);
            line(value == setting.Value, $"{setting.Key} {when}: {value ?? "(unset)"}");
        }
    }

    /// <summary>
    /// Keeps only the private DNS fields of a <c>dumpsys connectivity</c> line, so a report can be shared without the
    /// home network's addresses, router or signal details.
    /// </summary>
    internal static string SummarizePrivateDns(string line)
    {
        var fields = PrivateDnsField().Matches(line).Select(match => match.Value.Trim()).ToList();
        return fields.Count == 0 ? "(private DNS details hidden)" : string.Join(" ", fields);
    }

    [System.Text.RegularExpressions.GeneratedRegex(@"(UsePrivateDns: \S+|PrivateDnsServerName: \S+|ValidatedPrivateDnsAddresses: \[[^\]]*\])")]
    private static partial System.Text.RegularExpressions.Regex PrivateDnsField();

    private async Task ProbeAsync(string serial, string domain, DnsProbeResult? baseline, string when, Action<bool, string> line, CancellationToken ct)
    {
        var probe = await DnsProbe.RunAsync(adb, serial, domain, ct).ConfigureAwait(false);
        await ReportStateAsync(serial, when, line, ct).ConfigureAwait(false);
        var used = probe.Answer is DnsAnswer.Blocked or DnsAnswer.NotFound && baseline?.Answer == DnsAnswer.Resolved;
        var note = used
            ? "the box uses the new DNS"
            : baseline?.Answer == DnsAnswer.Resolved
                ? "the box does NOT use the new DNS"
                : "cannot tell (every test name was already blocked before: the network filters them)";
        line(used || baseline?.Answer != DnsAnswer.Resolved, $"DNS {when}: {domain} -> {Describe(probe)}: {note}");
    }

    private async Task ReportStateAsync(string serial, string when, Action<bool, string> line, CancellationToken ct)
    {
        var dump = await adb.ShellAsync(serial, ["dumpsys", "connectivity"], ct).ConfigureAwait(false);
        var state = dump.StandardOutput.Replace("\r", string.Empty, StringComparison.Ordinal).Split('\n')
            .Select(text => text.Trim())
            .Where(text => text.Contains("PrivateDns", StringComparison.OrdinalIgnoreCase))
            .Select(SummarizePrivateDns)
            .Distinct(StringComparer.Ordinal)
            .Take(3)
            .ToList();
        line(true, $"Private DNS state {when}: {(state.Count == 0 ? "not reported" : string.Join(" | ", state))}");
    }

    private static string Describe(DnsProbeResult probe) => probe.Answer switch
    {
        DnsAnswer.Resolved => probe.Address!,
        DnsAnswer.Blocked => $"{probe.Address} (blocked)",
        DnsAnswer.NotFound => "no answer",
        _ => "unreadable",
    };

    private static string Describe(RecipeStep step) => step switch
    {
        DisablePackageStep disable => "disable " + disable.Package,
        SetSettingStep setting => $"set {setting.Key}",
        InstallAppStep install => "install " + install.AppId,
        OpenAppStep open => "open " + open.AppId,
        CheckInternetStep => "Internet check",
        _ => step.ToString() ?? string.Empty,
    };
}
