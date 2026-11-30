using System.Text.RegularExpressions;

namespace Clairbox.Core.Adb;

/// <summary>
/// One word of a command sent to <c>adb shell</c>. The device runs it through its own shell, so only a strict
/// character set is accepted: no spaces, quotes, redirections, separators or substitutions.
/// </summary>
public readonly partial record struct ShellToken
{
    private ShellToken(string value) => Value = value;

    public string Value { get; }

    public static ShellToken From(string value)
    {
        if (!IsSafe(value))
        {
            throw new ArgumentException($"Unsafe shell token: '{value}'.", nameof(value));
        }

        return new ShellToken(value);
    }

    public static bool IsSafe(string? value) => value is not null && SafePattern().IsMatch(value);

    public override string ToString() => Value;

    public static implicit operator ShellToken(string value) => From(value);

    [GeneratedRegex(@"^[A-Za-z0-9._:/@=+,%?-]{1,256}\z")]
    private static partial Regex SafePattern();
}
