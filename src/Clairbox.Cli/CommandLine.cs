using Clairbox.Core.Adb;
using Clairbox.Core.Setup;

namespace Clairbox.Cli;

internal enum Command
{
    Find,
    Profile,
    Apply,
    Undo,
    Close,
}

/// <summary>What the command line asked for. Only checks the shape of the arguments: ids are checked against the catalog later.</summary>
internal sealed record CliOptions(
    Command Command,
    AdbEndpoint? Box = null,
    string? Pack = null,
    IReadOnlyList<string>? Recipes = null,
    string? Home = null,
    string? Dns = null,
    string? DnsHost = null,
    string? Player = null,
    bool Yes = false,
    bool SkipStore = false,
    bool KeepOpen = false,
    bool KeepDebugging = false,
    string? Adb = null);

/// <summary>Outcome of reading the arguments.</summary>
internal abstract record Parsed
{
    /// <summary>Run this.</summary>
    internal sealed record Run(CliOptions Options) : Parsed;

    /// <summary>Print this usage text on standard output and stop (exit code 0).</summary>
    internal sealed record Help(T Usage) : Parsed;

    internal sealed record Version : Parsed;

    /// <summary>A wrong command line: message and usage on standard error (exit code 2).</summary>
    internal sealed record Error(T Message, object[] Args, T Usage) : Parsed;
}

internal static class CommandLine
{
    private static readonly char[] Comma = [','];

    private static readonly Dictionary<string, Command> Commands = new(StringComparer.Ordinal)
    {
        ["find"] = Command.Find,
        ["profile"] = Command.Profile,
        ["apply"] = Command.Apply,
        ["undo"] = Command.Undo,
        ["close"] = Command.Close,
    };

    private static readonly Dictionary<Command, string[]> Valued = new()
    {
        [Command.Find] = ["--adb"],
        [Command.Profile] = ["--box", "--adb"],
        [Command.Apply] = ["--box", "--pack", "--recipes", "--home", "--dns", "--dns-host", "--player", "--adb"],
        [Command.Undo] = ["--box", "--adb"],
        [Command.Close] = ["--box", "--adb"],
    };

    private static readonly Dictionary<Command, string[]> Flags = new()
    {
        [Command.Find] = [],
        [Command.Profile] = ["--keep-open", "--keep-debugging"],
        [Command.Apply] = ["--yes", "--skip-store", "--keep-open", "--keep-debugging"],
        [Command.Undo] = ["--yes", "--keep-open", "--keep-debugging"],
        [Command.Close] = ["--keep-debugging"],
    };

    public static T UsageOf(Command command) => command switch
    {
        Command.Find => T.UsageFind,
        Command.Profile => T.UsageProfile,
        Command.Apply => T.UsageApply,
        Command.Undo => T.UsageUndo,
        _ => T.UsageClose,
    };

    public static Parsed Parse(IReadOnlyList<string> args)
    {
        if (args.Count == 0)
        {
            return new Parsed.Error(T.ErrUnknownCommand, [string.Empty], T.UsageTop);
        }

        var first = args[0];
        if (first is "--help" or "-h" or "help" or "-?")
        {
            return new Parsed.Help(T.UsageTop);
        }

        if (first is "--version")
        {
            return new Parsed.Version();
        }

        if (!Commands.TryGetValue(first, out var command))
        {
            return new Parsed.Error(T.ErrUnknownCommand, [first], T.UsageTop);
        }

        var usage = UsageOf(command);
        var values = new Dictionary<string, string>(StringComparer.Ordinal);
        var flags = new HashSet<string>(StringComparer.Ordinal);
        for (var i = 1; i < args.Count; i++)
        {
            var arg = args[i];
            if (arg is "--help" or "-h" or "-?")
            {
                return new Parsed.Help(usage);
            }

            if (!arg.StartsWith("--", StringComparison.Ordinal))
            {
                return new Parsed.Error(T.ErrUnexpectedArgument, [arg], usage);
            }

            var equals = arg.IndexOf('=', StringComparison.Ordinal);
            var name = equals > 0 ? arg[..equals] : arg;
            if (Flags[command].Contains(name, StringComparer.Ordinal) && equals < 0)
            {
                flags.Add(name);
            }
            else if (Valued[command].Contains(name, StringComparer.Ordinal))
            {
                string value;
                if (equals > 0)
                {
                    value = arg[(equals + 1)..];
                }
                else if (i + 1 < args.Count && !args[i + 1].StartsWith("--", StringComparison.Ordinal))
                {
                    value = args[++i];
                }
                else
                {
                    return new Parsed.Error(T.ErrMissingValue, [name], usage);
                }

                values[name] = value;
            }
            else
            {
                return new Parsed.Error(T.ErrUnknownOption, [first, arg], usage);
            }
        }

        string? Value(string name) => values.TryGetValue(name, out var value) && value.Length > 0 ? value : null;

        AdbEndpoint? box = null;
        if (command != Command.Find)
        {
            var text = Value("--box");
            if (text is null)
            {
                return new Parsed.Error(T.ErrMissingBox, [], usage);
            }

            if (!AdbEndpoint.TryParse(text, out box) || box is null)
            {
                return new Parsed.Error(T.ErrBadBox, [text], usage);
            }
        }

        var recipes = Value("--recipes")?.Split(Comma, StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries);
        var options = new CliOptions(
            command,
            box,
            Value("--pack"),
            recipes,
            Value("--home"),
            Value("--dns"),
            Value("--dns-host"),
            Value("--player"),
            flags.Contains("--yes"),
            flags.Contains("--skip-store"),
            flags.Contains("--keep-open"),
            flags.Contains("--keep-debugging"),
            Value("--adb"));

        if (command == Command.Apply)
        {
            if (options.Pack is not null && recipes is { Length: > 0 })
            {
                return new Parsed.Error(T.ErrPackAndRecipes, [], usage);
            }

            if (options.Dns is not null && options.DnsHost is not null)
            {
                return new Parsed.Error(T.ErrDnsAndHost, [], usage);
            }

            if (options.DnsHost is not null && !PrivateDnsHost.TryParse(options.DnsHost, out _, out var hostError))
            {
                return new Parsed.Error(T.ErrBadDnsHost, [hostError], usage);
            }

            if (options.Pack is null && recipes is not { Length: > 0 } && options.Home is null && options.Dns is null
                && options.DnsHost is null && options.Player is null)
            {
                return new Parsed.Error(T.ErrNothingChosen, [], usage);
            }
        }

        return new Parsed.Run(options);
    }
}
