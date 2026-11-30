using System.Text.RegularExpressions;
using Clairbox.Core.Adb;

namespace Clairbox.Core.Diagnostics;

public enum DnsAnswer
{
    /// <summary>The name resolved to a real address.</summary>
    Resolved,

    /// <summary>The resolver answered with a blocking address (0.0.0.0 or ::).</summary>
    Blocked,

    /// <summary>The name did not resolve at all.</summary>
    NotFound,

    /// <summary>The output could not be read.</summary>
    Unknown,
}

public sealed record DnsProbeResult(string Domain, DnsAnswer Answer, string? Address);

/// <summary>
/// Tells whether the box really uses a filtering DNS, not only whether the setting is stored: it asks the box to
/// resolve a name that the chosen resolver blocks. Uses the box's own ping (no root, no app).
/// </summary>
public static partial class DnsProbe
{
    /// <summary>
    /// Names each catalog resolver is documented to block, by DNS-over-TLS host name, in order of preference. The
    /// check uses the first one the box still resolves before the change, so a network that already filters some
    /// names (a router or an ad filter) does not hide the result.
    /// </summary>
    public static readonly IReadOnlyDictionary<string, IReadOnlyList<string>> TestDomains = new Dictionary<string, IReadOnlyList<string>>(StringComparer.OrdinalIgnoreCase)
    {
        // AdGuard DNS default filter: ad and tracking servers answer 0.0.0.0.
        ["dns.adguard-dns.com"] = ["doubleclick.net", "googleadservices.com", "app-measurement.com", "adsrvr.org"],

        // Cloudflare 1.1.1.2 family: its documented malware test name answers 0.0.0.0.
        ["security.cloudflare-dns.com"] = ["malware.testcategory.com"],
    };

    /// <summary>
    /// Probes the candidates in order and returns the first that resolves, or the first candidate's answer when
    /// every one is already blocked.
    /// </summary>
    public static async Task<DnsProbeResult> BaselineAsync(IAdbClient adb, string serial, IReadOnlyList<string> candidates, CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(candidates);
        DnsProbeResult? first = null;
        foreach (var candidate in candidates)
        {
            var result = await RunAsync(adb, serial, candidate, cancellationToken).ConfigureAwait(false);
            if (result.Answer == DnsAnswer.Resolved)
            {
                return result;
            }

            first ??= result;
        }

        return first ?? throw new ArgumentException("No test name.", nameof(candidates));
    }

    public static async Task<DnsProbeResult> RunAsync(IAdbClient adb, string serial, string domain, CancellationToken cancellationToken = default)
    {
        var result = await adb.ShellAsync(serial, ["ping", "-c", "1", "-W", "3", domain], cancellationToken).ConfigureAwait(false);
        return Parse(domain, result.CombinedOutput);
    }

    internal static DnsProbeResult Parse(string domain, string output)
    {
        var header = PingHeader().Match(output);
        if (header.Success)
        {
            var address = header.Groups[1].Value;
            // Resolvers block with 0.0.0.0 (or ::), which Android's ping prints as the loopback address. A public
            // name never resolves to loopback, so both mean blocked.
            var blocked = address is "0.0.0.0" or "::" or "0:0:0:0:0:0:0:0" or "127.0.0.1" or "::1";
            return new DnsProbeResult(domain, blocked ? DnsAnswer.Blocked : DnsAnswer.Resolved, address);
        }

        return output.Contains("unknown host", StringComparison.OrdinalIgnoreCase)
               || output.Contains("Name or service not known", StringComparison.OrdinalIgnoreCase)
            ? new DnsProbeResult(domain, DnsAnswer.NotFound, null)
            : new DnsProbeResult(domain, DnsAnswer.Unknown, null);
    }

    [GeneratedRegex(@"PING6?\s+\S+\s+\(([0-9a-fA-F:.]+)\)")]
    private static partial Regex PingHeader();
}
