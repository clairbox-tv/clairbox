using System.Globalization;
using System.Net;
using System.Text.RegularExpressions;
using Clairbox.Core.Adb;

namespace Clairbox.Core.Setup;

/// <summary>Why a typed private DNS host name was refused.</summary>
public enum PrivateDnsHostError
{
    /// <summary>Nothing typed yet.</summary>
    Empty,

    /// <summary>An IP address: Android's private DNS needs the provider's DNS-over-TLS host name.</summary>
    IpAddress,

    /// <summary>More than a host name: spaces, a scheme (https://), a path, a port, credentials or a query.</summary>
    NotJustAName,

    /// <summary>A character a host name cannot have (accents that do not convert, symbols, underscores...).</summary>
    BadCharacters,

    /// <summary>Not a valid DNS name: no dot, an empty or too long part, a hyphen at an edge, or over 253 characters.</summary>
    BadShape,
}

/// <summary>
/// Validates the DNS-over-TLS host name a user types for a custom private DNS (the same field as "Private DNS
/// provider hostname" in Android's settings). The value only leaves here as a <see cref="ShellToken"/>.
/// </summary>
public static partial class PrivateDnsHost
{
    public const int MaxLength = 253;
    public const int MaxLabelLength = 63;

    /// <summary>Characters that mean the text is more than a name: a scheme, a path, a port, credentials, a query.</summary>
    private static readonly char[] Structure = [':', '/', '\\', '?', '#', '@', '[', ']'];

    /// <summary>
    /// Checks the text. Surrounding blanks (a pasted newline) are ignored; anything else is judged as typed. On success
    /// <paramref name="host"/> is the lower-case ASCII name (an international name comes out as punycode).
    /// </summary>
    public static bool TryParse(string? input, out ShellToken host, out PrivateDnsHostError error)
    {
        host = default;
        var text = input?.Trim() ?? string.Empty;
        if (text.Length == 0)
        {
            error = PrivateDnsHostError.Empty;
            return false;
        }

        if (text.Any(c => char.IsWhiteSpace(c) || char.IsControl(c)) || text.IndexOfAny(Structure) >= 0)
        {
            // "[::1]" and "::1" are addresses, so they get the clearer message.
            error = IsAddress(text) ? PrivateDnsHostError.IpAddress : PrivateDnsHostError.NotJustAName;
            return false;
        }

        if (IsAddress(text))
        {
            error = PrivateDnsHostError.IpAddress;
            return false;
        }

        var ascii = text;
        if (text.Any(c => c > 127))
        {
            try
            {
                ascii = new IdnMapping { UseStd3AsciiRules = true }.GetAscii(text);
            }
            catch (ArgumentException)
            {
                error = PrivateDnsHostError.BadCharacters;
                return false;
            }
        }

        ascii = ascii.ToLowerInvariant();
        if (ascii.Any(c => !(c is >= 'a' and <= 'z' or >= '0' and <= '9' or '-' or '.')))
        {
            error = PrivateDnsHostError.BadCharacters;
            return false;
        }

        var labels = ascii.Split('.');
        if (labels[^1].All(char.IsAsciiDigit) && labels[^1].Length > 0)
        {
            // 1.1.1.1, 999.1.1.1, 123: numbers, not a name with a real suffix.
            error = PrivateDnsHostError.IpAddress;
            return false;
        }

        if (ascii.Length > MaxLength || labels.Length < 2 || labels.Any(label => !Label().IsMatch(label)))
        {
            error = PrivateDnsHostError.BadShape;
            return false;
        }

        host = ShellToken.From(ascii);
        error = PrivateDnsHostError.Empty;
        return true;
    }

    /// <summary>The normalized host name, or null when the text is not a valid one.</summary>
    public static string? Normalize(string? input) => TryParse(input, out var host, out _) ? host.Value : null;

    private static bool IsAddress(string text) =>
        IPAddress.TryParse(text.Trim('[', ']'), out _);

    [GeneratedRegex("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$")]
    private static partial Regex Label();
}
