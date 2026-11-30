using System.Text;
using System.Text.Json;
using System.Text.Json.Serialization;

namespace Clairbox.Core.Recipes;

/// <summary>What must be done to put a change back.</summary>
[JsonPolymorphic(TypeDiscriminatorPropertyName = "undo")]
[JsonDerivedType(typeof(EnablePackageUndo), "enable-package")]
[JsonDerivedType(typeof(RestoreSettingUndo), "restore-setting")]
[JsonDerivedType(typeof(UninstallPackageUndo), "uninstall-package")]
public abstract record UndoAction;

public sealed record EnablePackageUndo(string Package) : UndoAction;

/// <summary>Restores a setting; a null previous value means the setting did not exist and is deleted.</summary>
public sealed record RestoreSettingUndo(string Namespace, string Key, string? PreviousValue) : UndoAction;

/// <summary>Removes an app that Clairbox installed itself (it was absent before).</summary>
public sealed record UninstallPackageUndo(string Package) : UndoAction;

public enum JournalStatus
{
    /// <summary>Written before the change is sent: if Clairbox stops here, the change may or may not be applied.</summary>
    Pending,
    Done,
    Failed,
    Undone,
}

/// <summary>One change made to a box. A later line with the same id replaces the status of an earlier one.</summary>
public sealed record JournalEntry(
    string Id,
    DateTimeOffset Time,
    string RecipeId,
    string Description,
    UndoAction Undo,
    JournalStatus Status);

/// <summary>Per-box, append-only record of every change, kept on the PC.</summary>
public interface IJournalStore
{
    void Append(string deviceId, JournalEntry entry);

    /// <summary>Entries in the order they were first written, each with its latest status.</summary>
    IReadOnlyList<JournalEntry> Read(string deviceId);
}

/// <summary>Journal in JSON lines, one file per box (named after its id), flushed on each line.</summary>
public sealed class FileJournalStore(string directory) : IJournalStore
{
    private static readonly JsonSerializerOptions Options = new()
    {
        PropertyNamingPolicy = JsonNamingPolicy.CamelCase,
        Converters = { new JsonStringEnumConverter(JsonNamingPolicy.CamelCase) },
    };

    public void Append(string deviceId, JournalEntry entry)
    {
        Directory.CreateDirectory(directory);
        var line = JsonSerializer.Serialize(entry, Options) + "\n";
        using var stream = new FileStream(PathFor(deviceId), FileMode.Append, FileAccess.Write, FileShare.Read);
        var bytes = Encoding.UTF8.GetBytes(line);
        stream.Write(bytes);
        stream.Flush(flushToDisk: true);
    }

    public IReadOnlyList<JournalEntry> Read(string deviceId)
    {
        var path = PathFor(deviceId);
        if (!File.Exists(path))
        {
            return [];
        }

        var entries = new List<JournalEntry>();
        foreach (var line in File.ReadLines(path))
        {
            if (string.IsNullOrWhiteSpace(line))
            {
                continue;
            }

            JournalEntry? entry;
            try
            {
                entry = JsonSerializer.Deserialize<JournalEntry>(line, Options);
            }
            catch (JsonException)
            {
                // A line cut by a crash or power loss: the lines before it stay usable.
                continue;
            }

            if (entry is not null)
            {
                entries.Add(entry);
            }
        }

        return JournalHistory.Collapse(entries);
    }

    private string PathFor(string deviceId) =>
        Path.Combine(directory, DeviceIdentity.IsValid(deviceId)
            ? $"{deviceId}.jsonl"
            : throw new ArgumentException("Invalid device id.", nameof(deviceId)));
}

/// <summary>Journal kept in memory (tests).</summary>
public sealed class MemoryJournalStore : IJournalStore
{
    private readonly Dictionary<string, List<JournalEntry>> _lines = new(StringComparer.Ordinal);

    public void Append(string deviceId, JournalEntry entry)
    {
        if (!_lines.TryGetValue(deviceId, out var list))
        {
            _lines[deviceId] = list = [];
        }

        list.Add(entry);
    }

    public IReadOnlyList<JournalEntry> Read(string deviceId) =>
        _lines.TryGetValue(deviceId, out var list) ? JournalHistory.Collapse(list) : [];
}

internal static class JournalHistory
{
    public static IReadOnlyList<JournalEntry> Collapse(IEnumerable<JournalEntry> lines)
    {
        var order = new List<string>();
        var latest = new Dictionary<string, JournalEntry>(StringComparer.Ordinal);
        foreach (var line in lines)
        {
            if (!latest.ContainsKey(line.Id))
            {
                order.Add(line.Id);
            }

            latest[line.Id] = line;
        }

        return order.Select(id => latest[id]).ToList();
    }
}
