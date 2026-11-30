using System.Globalization;
using Clairbox.Core.Adb;
using Clairbox.Core.Apks;
using Clairbox.Core.Catalog;
using Clairbox.Core.Devices;

namespace Clairbox.Core.Recipes;

public enum StepOutcome
{
    /// <summary>Changed and recorded in the journal.</summary>
    Applied,

    /// <summary>Nothing to do (already in the wanted state, or the app is not on this box).</summary>
    Skipped,

    /// <summary>The store page is open on the TV: the user finishes the install with the remote.</summary>
    WaitingForUser,

    Failed,
}

/// <summary>Why a step failed or was skipped, so the window can show a cause and an action.</summary>
public enum StepFailure
{
    None,
    Protected,
    NotAllowed,
    NotSupported,
    NotInThisStore,
    NoStoreOnBox,
    FileNotVerified,
    Download,
    Refused,

    /// <summary>The box could not tell which apps open Home, Settings or the TV inputs: nothing is disabled.</summary>
    CannotCheck,

    /// <summary>The box no longer reaches the Internet (after a private DNS change).</summary>
    NoInternet,
}

public sealed record StepResult(RecipeStep Step, StepOutcome Outcome, string Detail, StepFailure Failure = StepFailure.None);

public sealed record RecipeReport(string RecipeId, IReadOnlyList<StepResult> Steps)
{
    public bool Succeeded => Steps.All(step => step.Outcome != StepOutcome.Failed);
}

public sealed record RollbackReport(int Undone, IReadOnlyList<string> Failures)
{
    public bool Succeeded => Failures.Count == 0;
}

/// <summary>
/// Runs catalog recipes on a box. Every change is journaled, with how to undo it, before it is sent; the journal is
/// what "Undo everything" replays, in reverse order.
/// </summary>
public sealed partial class RecipeEngine(IAdbClient adb, IJournalStore journal, IApkSource apks, TimeProvider? clock = null)
{
    private readonly TimeProvider _clock = clock ?? TimeProvider.System;
    private readonly Dictionary<string, HashSet<string>?> _handlers = new(StringComparer.Ordinal);

    /// <summary>Pause between Internet checks after a private DNS change.</summary>
    public TimeSpan InternetRetryDelay { get; init; } = TimeSpan.FromSeconds(3);

    public async Task<RecipeReport> ApplyAsync(
        DeviceProfile device,
        string deviceId,
        CatalogDocument catalog,
        CatalogRecipe recipe,
        IProgress<StepResult>? progress = null,
        CancellationToken cancellationToken = default)
    {
        var results = new List<StepResult>();
        foreach (var step in recipe.Steps)
        {
            var result = await ApplyStepAsync(device, deviceId, catalog, recipe.Id, step, cancellationToken).ConfigureAwait(false);
            results.Add(result);
            progress?.Report(result);
            if (result.Outcome == StepOutcome.Failed)
            {
                // Stop at the first failure: the user chooses between keeping what was done and undoing it.
                break;
            }
        }

        return new RecipeReport(recipe.Id, results);
    }

    /// <summary>Runs one step. Used by the wizard, which pauses after a store page is opened.</summary>
    public async Task<StepResult> ApplyStepAsync(
        DeviceProfile device,
        string deviceId,
        CatalogDocument catalog,
        string recipeId,
        RecipeStep step,
        CancellationToken cancellationToken = default)
    {
        cancellationToken.ThrowIfCancellationRequested();
        try
        {
            return step switch
            {
                DisablePackageStep disable => await DisableAsync(device, deviceId, recipeId, disable, cancellationToken).ConfigureAwait(false),
                SetSettingStep setting => await SetAsync(device, deviceId, recipeId, setting, cancellationToken).ConfigureAwait(false),
                InstallAppStep install => await InstallAsync(device, deviceId, catalog, recipeId, install, cancellationToken).ConfigureAwait(false),
                OpenAppStep open => await OpenAsync(device, catalog, open, cancellationToken).ConfigureAwait(false),
                CheckInternetStep check => await CheckInternetAsync(device.Serial, check, cancellationToken).ConfigureAwait(false),
                _ => new StepResult(step, StepOutcome.Failed, "Unknown step."),
            };
        }
        catch (Exception ex) when (ex is ApkVerificationException or HttpRequestException or IOException)
        {
            return new StepResult(step, StepOutcome.Failed, ex.Message, ex is ApkVerificationException ? StepFailure.FileNotVerified : StepFailure.Download);
        }
    }

    /// <summary>
    /// After a store page was opened: records the app as installed by Clairbox once it is really on the box, so that
    /// "Undo everything" can remove it.
    /// </summary>
    public async Task<bool> ConfirmStoreInstallAsync(
        DeviceProfile device,
        string deviceId,
        string recipeId,
        CatalogApp app,
        CancellationToken cancellationToken = default)
    {
        if (!await IsInstalledAsync(device.Serial, app.Package, cancellationToken).ConfigureAwait(false))
        {
            return false;
        }

        if (journal.Read(deviceId).Any(entry => entry.Undo is UninstallPackageUndo undo
                                                && undo.Package == app.Package
                                                && entry.Status == JournalStatus.Done))
        {
            return true;
        }

        Record(deviceId, NewId(), recipeId, $"Installed {app.Name} from the store", new UninstallPackageUndo(app.Package), JournalStatus.Done);
        return true;
    }

    /// <summary>Undoes every change still in effect on this box, newest first.</summary>
    public async Task<RollbackReport> RollbackAsync(string serial, string deviceId, CancellationToken cancellationToken = default)
    {
        var failures = new List<string>();
        var undone = 0;
        var toUndo = journal.Read(deviceId)
            .Where(entry => entry.Status is JournalStatus.Done or JournalStatus.Pending)
            .Reverse()
            .ToList();
        foreach (var entry in toUndo)
        {
            cancellationToken.ThrowIfCancellationRequested();
            if (await UndoAsync(serial, entry.Undo, cancellationToken).ConfigureAwait(false))
            {
                journal.Append(deviceId, entry with { Time = _clock.GetUtcNow(), Status = JournalStatus.Undone });
                undone++;
            }
            else
            {
                failures.Add(entry.Description);
            }
        }

        return new RollbackReport(undone, failures);
    }

    /// <summary>Undoes the changes of one recipe only (for example a private DNS whose Internet check failed).</summary>
    public async Task<RollbackReport> UndoRecipeAsync(string serial, string deviceId, string recipeId, CancellationToken cancellationToken = default)
    {
        var failures = new List<string>();
        var undone = 0;
        foreach (var entry in ActiveChanges(deviceId).Where(entry => entry.RecipeId == recipeId).Reverse().ToList())
        {
            if (await UndoAsync(serial, entry.Undo, cancellationToken).ConfigureAwait(false))
            {
                journal.Append(deviceId, entry with { Time = _clock.GetUtcNow(), Status = JournalStatus.Undone });
                undone++;
            }
            else
            {
                failures.Add(entry.Description);
            }
        }

        return new RollbackReport(undone, failures);
    }

    /// <summary>Changes of this box that "Undo everything" would put back.</summary>
    public IReadOnlyList<JournalEntry> ActiveChanges(string deviceId) =>
        journal.Read(deviceId).Where(entry => entry.Status is JournalStatus.Done or JournalStatus.Pending).ToList();

    private async Task<StepResult> DisableAsync(DeviceProfile device, string deviceId, string recipeId, DisablePackageStep step, CancellationToken ct)
    {
        // Checked again here: the catalog was validated, but this line must hold whatever produced the step.
        if (!CatalogValidator.IsPackageName(step.Package) || Safety.IsProtected(step.Package))
        {
            return new StepResult(step, StepOutcome.Failed, $"{step.Package} is protected.", StepFailure.Protected);
        }

        if (!await IsInstalledAsync(device.Serial, step.Package, ct).ConfigureAwait(false))
        {
            return new StepResult(step, StepOutcome.Skipped, $"{step.Package} is not on this box.");
        }

        var guard = await GuardAsync(device, step.Package, ct).ConfigureAwait(false);
        if (guard != StepFailure.None)
        {
            return new StepResult(step, StepOutcome.Skipped, $"{step.Package} is needed by this box.", guard);
        }

        var disabled = await adb.ShellAsync(device.Serial, ["pm", "list", "packages", "-d", step.Package], ct).ConfigureAwait(false);
        if (AdbOutputParser.ParsePackages(disabled.StandardOutput).Contains(step.Package))
        {
            return new StepResult(step, StepOutcome.Skipped, $"{step.Package} is already disabled.");
        }

        var id = NewId();
        var description = $"Disabled {step.Package}";
        Record(deviceId, id, recipeId, description, new EnablePackageUndo(step.Package), JournalStatus.Pending);
        var result = await adb.ShellAsync(device.Serial, ["pm", "disable-user", "--user", "0", step.Package], ct).ConfigureAwait(false);
        var ok = result.Succeeded && result.StandardOutput.Contains("disabled-user", StringComparison.Ordinal);
        Record(deviceId, id, recipeId, description, new EnablePackageUndo(step.Package), ok ? JournalStatus.Done : JournalStatus.Failed);
        return new StepResult(step, ok ? StepOutcome.Applied : StepOutcome.Failed, ok ? description : result.CombinedOutput, ok ? StepFailure.None : StepFailure.Refused);
    }

    private async Task<StepResult> SetAsync(DeviceProfile device, string deviceId, string recipeId, SetSettingStep step, CancellationToken ct)
    {
        if (!Safety.IsAllowedSetting(step.Namespace, step.Key) || !ShellToken.IsSafe(step.Value))
        {
            return new StepResult(step, StepOutcome.Failed, $"{step.Namespace}/{step.Key} is not allowed.", StepFailure.NotAllowed);
        }

        if (step.Key.StartsWith("private_dns", StringComparison.Ordinal) && !device.SupportsPrivateDns)
        {
            return new StepResult(step, StepOutcome.Skipped, "Private DNS is not supported on this box.", StepFailure.NotSupported);
        }

        var previous = await ReadSettingAsync(device.Serial, step.Namespace, step.Key, ct).ConfigureAwait(false);
        if (previous == step.Value)
        {
            return new StepResult(step, StepOutcome.Skipped, $"{step.Key} is already {step.Value}.");
        }

        if (previous is not null && !ShellToken.IsSafe(previous))
        {
            // The old value could not be written back safely: do not change it.
            return new StepResult(step, StepOutcome.Failed, $"{step.Key} has a value Clairbox cannot restore.");
        }

        var id = NewId();
        var undo = new RestoreSettingUndo(step.Namespace, step.Key, previous);
        var description = $"Set {step.Key} to {step.Value}";
        Record(deviceId, id, recipeId, description, undo, JournalStatus.Pending);
        await adb.ShellAsync(device.Serial, ["settings", "put", step.Namespace, step.Key, step.Value], ct).ConfigureAwait(false);
        var ok = await ReadSettingAsync(device.Serial, step.Namespace, step.Key, ct).ConfigureAwait(false) == step.Value;
        Record(deviceId, id, recipeId, description, undo, ok ? JournalStatus.Done : JournalStatus.Failed);
        return new StepResult(step, ok ? StepOutcome.Applied : StepOutcome.Failed, description, ok ? StepFailure.None : StepFailure.Refused);
    }

    private async Task<StepResult> InstallAsync(
        DeviceProfile device, string deviceId, CatalogDocument catalog, string recipeId, InstallAppStep step, CancellationToken ct)
    {
        var app = catalog.FindApp(step.AppId);
        if (app is null)
        {
            return new StepResult(step, StepOutcome.Failed, $"Unknown app {step.AppId}.");
        }

        if (await IsInstalledAsync(device.Serial, app.Package, ct).ConfigureAwait(false))
        {
            return new StepResult(step, StepOutcome.Skipped, $"{app.Name} is already installed.");
        }

        if (app.Install.Method == InstallMethods.Store)
        {
            switch (StoreAvailability.For(app, device))
            {
                case Availability.NotInThisStore:
                    return new StepResult(step, StepOutcome.Skipped, $"{app.Name} is not in this box's store.", StepFailure.NotInThisStore);
                case Availability.NoStoreOnBox:
                    return new StepResult(step, StepOutcome.Skipped, "This box has no Google Play Store.", StepFailure.NoStoreOnBox);
            }

            // Opens the app's page in the box's own store; nothing is installed without the user.
            ShellToken uri = device.Family == DeviceFamily.FireOs
                ? $"amzn://apps/android?p={app.Package}"
                : $"market://details?id={app.Package}";
            var opened = await adb.ShellAsync(
                device.Serial,
                ["am", "start", "-a", "android.intent.action.VIEW", "-d", uri],
                ct).ConfigureAwait(false);
            if (opened.CombinedOutput.Contains("unable to resolve Intent", StringComparison.Ordinal))
            {
                // No store app answers on this box (uncertified boxes, emulators without Google Play).
                return new StepResult(step, StepOutcome.Skipped, "This box has no store that can open the app page.", StepFailure.NoStoreOnBox);
            }

            var ok = opened.Succeeded && !opened.CombinedOutput.Contains("Error", StringComparison.Ordinal);
            return new StepResult(step, ok ? StepOutcome.WaitingForUser : StepOutcome.Failed, ok ? app.Name : opened.CombinedOutput, ok ? StepFailure.None : StepFailure.Refused);
        }

        var apk = await apks.FetchAsync(app, ct).ConfigureAwait(false);
        var id = NewId();
        var description = string.Create(CultureInfo.InvariantCulture, $"Installed {app.Name}");
        var undo = new UninstallPackageUndo(app.Package);
        Record(deviceId, id, recipeId, description, undo, JournalStatus.Pending);
        var result = await adb.InstallAsync(device.Serial, apk, ct).ConfigureAwait(false);
        var installed = result.Succeeded && await IsInstalledAsync(device.Serial, app.Package, ct).ConfigureAwait(false);
        Record(deviceId, id, recipeId, description, undo, installed ? JournalStatus.Done : JournalStatus.Failed);
        return new StepResult(step, installed ? StepOutcome.Applied : StepOutcome.Failed, installed ? description : result.CombinedOutput, installed ? StepFailure.None : StepFailure.Refused);
    }

    /// <summary>
    /// Opens an installed app on the TV with its launcher entry (<c>monkey -p pkg -c LEANBACK_LAUNCHER 1</c>, then the
    /// phone launcher category). The app then guides the user, for example to make itself the home screen: Clairbox
    /// turns on no accessibility service itself and never stops an app (a force-stop on a launcher removes its
    /// accessibility service on Android 9). Nothing changes on the box, so nothing is journaled nor undone.
    /// </summary>
    private async Task<StepResult> OpenAsync(DeviceProfile device, CatalogDocument catalog, OpenAppStep step, CancellationToken ct)
    {
        var app = catalog.FindApp(step.AppId);
        if (app is null || !CatalogValidator.IsPackageName(app.Package))
        {
            return new StepResult(step, StepOutcome.Failed, $"Unknown app {step.AppId}.");
        }

        if (!await IsInstalledAsync(device.Serial, app.Package, ct).ConfigureAwait(false))
        {
            // Not installed (the user passed on it): nothing to open, the run goes on.
            return new StepResult(step, StepOutcome.Skipped, $"{app.Name} is not on this box.");
        }

        var output = string.Empty;
        foreach (var category in LaunchCategories)
        {
            var result = await adb.ShellAsync(device.Serial, ["monkey", "-p", app.Package, "-c", category, "1"], ct).ConfigureAwait(false);
            output = result.CombinedOutput;
            if (result.Succeeded
                && !output.Contains("No activities found", StringComparison.Ordinal)
                && !output.Contains("monkey aborted", StringComparison.Ordinal)
                && !output.Contains("Error", StringComparison.Ordinal))
            {
                return new StepResult(step, StepOutcome.Applied, $"Opened {app.Name} on the TV");
            }
        }

        // Not fatal: the app is installed, and the user can open it from the TV's own app list.
        return new StepResult(step, StepOutcome.Skipped, output.Trim(), StepFailure.Refused);
    }

    private static readonly string[] LaunchCategories = ["android.intent.category.LEANBACK_LAUNCHER", "android.intent.category.LAUNCHER"];

    /// <summary>
    /// Box-specific guards, ported from CleanYourTV's disable.sh (MIT): never disable the app that opens Home, the
    /// TV inputs or Settings on this box, nor a TV input driver. When the box cannot answer, nothing is disabled.
    /// </summary>
    private async Task<StepFailure> GuardAsync(DeviceProfile device, string package, CancellationToken ct)
    {
        if (package == device.CurrentLauncherPackage)
        {
            return StepFailure.Protected;
        }

        if (!_handlers.TryGetValue(device.Serial, out var handlers))
        {
            handlers = await ReadHandlersAsync(device.Serial, ct).ConfigureAwait(false);
            _handlers[device.Serial] = handlers;
        }

        if (handlers is null)
        {
            return StepFailure.CannotCheck;
        }

        if (handlers.Contains(package))
        {
            return StepFailure.Protected;
        }

        var dump = await adb.ShellAsync(device.Serial, ["dumpsys", "package", package], ct).ConfigureAwait(false);
        var text = dump.StandardOutput;
        if (!text.Contains($"Package [{package}]", StringComparison.Ordinal))
        {
            return StepFailure.CannotCheck;
        }

        return text.Contains("android.permission.TV_INPUT_HARDWARE", StringComparison.Ordinal)
               || text.Contains("android.media.tv.TvInputService", StringComparison.Ordinal)
            ? StepFailure.Protected
            : StepFailure.None;
    }

    /// <summary>Apps that answer Home, the TV input channels and Settings; null when the box does not say.</summary>
    private async Task<HashSet<string>?> ReadHandlersAsync(string serial, CancellationToken ct)
    {
        var home = await adb.ShellAsync(serial, ["cmd", "package", "query-activities", "--brief", "-a", "android.intent.action.MAIN", "-c", "android.intent.category.HOME"], ct).ConfigureAwait(false);
        var inputs = await adb.ShellAsync(serial, ["cmd", "package", "query-activities", "--brief", "-a", "android.intent.action.VIEW", "-t", "vnd.android.cursor.item/channel"], ct).ConfigureAwait(false);
        var settings = await adb.ShellAsync(serial, ["cmd", "package", "query-activities", "--brief", "-a", "android.settings.SETTINGS"], ct).ConfigureAwait(false);
        var settingsApps = ParseHandlers(settings.StandardOutput);
        var homeApps = ParseHandlers(home.StandardOutput);
        if (settingsApps.Count == 0 || homeApps.Count == 0)
        {
            return null;
        }

        settingsApps.UnionWith(homeApps);
        settingsApps.UnionWith(ParseHandlers(inputs.StandardOutput));
        return settingsApps;
    }

    internal static HashSet<string> ParseHandlers(string output) =>
        output.Replace("\r", string.Empty, StringComparison.Ordinal)
            .Split('\n')
            .Select(line => HandlerLine().Match(line))
            .Where(match => match.Success)
            .Select(match => match.Groups[1].Value)
            .ToHashSet(StringComparer.Ordinal);

    [System.Text.RegularExpressions.GeneratedRegex(@"^\s*([A-Za-z_][A-Za-z0-9_]*(?:\.[A-Za-z0-9_]+)+)/")]
    private static partial System.Text.RegularExpressions.Regex HandlerLine();

    private async Task<StepResult> CheckInternetAsync(string serial, CheckInternetStep step, CancellationToken ct)
    {
        for (var attempt = 0; attempt < 4; attempt++)
        {
            if (attempt > 0)
            {
                await Task.Delay(InternetRetryDelay, _clock, ct).ConfigureAwait(false);
            }

            // A broken private DNS shows as names that no longer resolve. Some networks (and emulators) drop ping
            // itself, so a resolved name counts even when no reply comes back.
            var ping = await adb.ShellAsync(serial, ["ping", "-c", "1", "-W", "5", "connectivitycheck.gstatic.com"], ct).ConfigureAwait(false);
            if (ping.StandardOutput.Contains("bytes from", StringComparison.Ordinal)
                || Diagnostics.DnsProbe.Parse("connectivitycheck.gstatic.com", ping.CombinedOutput).Answer == Diagnostics.DnsAnswer.Resolved)
            {
                return new StepResult(step, StepOutcome.Applied, "Internet OK");
            }
        }

        return new StepResult(step, StepOutcome.Failed, "No Internet", StepFailure.NoInternet);
    }

    private async Task<bool> UndoAsync(string serial, UndoAction undo, CancellationToken ct)
    {
        switch (undo)
        {
            case EnablePackageUndo enable when CatalogValidator.IsPackageName(enable.Package):
            {
                var result = await adb.ShellAsync(serial, ["pm", "enable", enable.Package], ct).ConfigureAwait(false);
                return result.Succeeded;
            }

            case RestoreSettingUndo restore when Safety.IsAllowedSetting(restore.Namespace, restore.Key):
            {
                if (restore.PreviousValue is null)
                {
                    await adb.ShellAsync(serial, ["settings", "delete", restore.Namespace, restore.Key], ct).ConfigureAwait(false);
                }
                else if (ShellToken.IsSafe(restore.PreviousValue))
                {
                    await adb.ShellAsync(serial, ["settings", "put", restore.Namespace, restore.Key, restore.PreviousValue], ct).ConfigureAwait(false);
                }
                else
                {
                    return false;
                }

                return await ReadSettingAsync(serial, restore.Namespace, restore.Key, ct).ConfigureAwait(false) == restore.PreviousValue;
            }

            case UninstallPackageUndo uninstall when CatalogValidator.IsPackageName(uninstall.Package):
            {
                if (!await IsInstalledAsync(serial, uninstall.Package, ct).ConfigureAwait(false))
                {
                    return true;
                }

                var result = await adb.ShellAsync(serial, ["pm", "uninstall", uninstall.Package], ct).ConfigureAwait(false);
                return result.Succeeded && result.StandardOutput.Contains("Success", StringComparison.Ordinal);
            }

            default:
                return false;
        }
    }

    private async Task<bool> IsInstalledAsync(string serial, string package, CancellationToken ct)
    {
        var result = await adb.ShellAsync(serial, ["pm", "path", package], ct).ConfigureAwait(false);
        return result.StandardOutput.Contains("package:", StringComparison.Ordinal);
    }

    /// <summary>Reads a setting; null when it does not exist (Android prints "null").</summary>
    private async Task<string?> ReadSettingAsync(string serial, string ns, string key, CancellationToken ct)
    {
        var result = await adb.ShellAsync(serial, ["settings", "get", ns, key], ct).ConfigureAwait(false);
        var value = result.StandardOutput.Trim();
        return value.Length == 0 || value == "null" ? null : value;
    }

    private void Record(string deviceId, string id, string recipeId, string description, UndoAction undo, JournalStatus status) =>
        journal.Append(deviceId, new JournalEntry(id, _clock.GetUtcNow(), recipeId, description, undo, status));

    private static string NewId() => Guid.NewGuid().ToString("N");
}
