using System.Globalization;
using System.Text.RegularExpressions;

namespace Clairbox.Core.Adb;

/// <summary>Parses the text output of adb commands. Pure functions, unit tested.</summary>
public static partial class AdbOutputParser
{
    public static IReadOnlyList<AdbDevice> ParseDevices(string output)
    {
        var devices = new List<AdbDevice>();
        foreach (var rawLine in SplitLines(output))
        {
            var line = rawLine.Trim();
            if (line.Length == 0
                || line.StartsWith("List of devices", StringComparison.Ordinal)
                || line.StartsWith('*'))
            {
                continue;
            }

            var parts = line.Split((char[]?)null, StringSplitOptions.RemoveEmptyEntries);
            if (parts.Length < 2)
            {
                continue;
            }

            var state = parts[1] switch
            {
                "device" => AdbDeviceState.Online,
                "unauthorized" => AdbDeviceState.Unauthorized,
                "offline" => AdbDeviceState.Offline,
                _ => AdbDeviceState.Other,
            };
            string? model = null;
            string? product = null;
            foreach (var part in parts.Skip(2))
            {
                if (part.StartsWith("model:", StringComparison.Ordinal))
                {
                    model = part["model:".Length..].Replace('_', ' ');
                }
                else if (part.StartsWith("product:", StringComparison.Ordinal))
                {
                    product = part["product:".Length..];
                }
            }

            devices.Add(new AdbDevice(parts[0], state, model, product));
        }

        return devices;
    }

    /// <summary>Parses <c>adb mdns services</c> into endpoints with their service type.</summary>
    public static IReadOnlyList<MdnsService> ParseMdnsServices(string output)
    {
        var services = new List<MdnsService>();
        foreach (var line in SplitLines(output))
        {
            var match = MdnsLine().Match(line);
            if (!match.Success)
            {
                continue;
            }

            if (AdbEndpoint.TryParse(match.Groups["endpoint"].Value, out var endpoint) && endpoint is not null)
            {
                services.Add(new MdnsService(match.Groups["name"].Value, match.Groups["type"].Value, endpoint));
            }
        }

        return services;
    }

    /// <summary>Parses <c>getprop</c> output ("[key]: [value]").</summary>
    public static IReadOnlyDictionary<string, string> ParseGetprop(string output)
    {
        var props = new Dictionary<string, string>(StringComparer.Ordinal);
        foreach (var line in SplitLines(output))
        {
            var match = GetpropLine().Match(line);
            if (match.Success)
            {
                props[match.Groups["key"].Value] = match.Groups["value"].Value;
            }
        }

        return props;
    }

    /// <summary>Interprets the output of <c>adb connect</c>, which exits 0 even on failure.</summary>
    public static bool IsConnectSuccess(string output) =>
        output.Contains("connected to", StringComparison.OrdinalIgnoreCase)
        && !output.Contains("failed", StringComparison.OrdinalIgnoreCase)
        && !output.Contains("cannot", StringComparison.OrdinalIgnoreCase);

    /// <summary>Interprets the output of <c>adb pair</c>.</summary>
    public static bool IsPairSuccess(string output) =>
        output.Contains("Successfully paired", StringComparison.OrdinalIgnoreCase);

    /// <summary>Reads the "Available" kilobytes of the first data row of <c>df -k</c>.</summary>
    public static long? ParseDfAvailableKilobytes(string output)
    {
        foreach (var line in SplitLines(output).Skip(1))
        {
            var parts = line.Split((char[]?)null, StringSplitOptions.RemoveEmptyEntries);
            if (parts.Length >= 4
                && long.TryParse(parts[3], NumberStyles.None, CultureInfo.InvariantCulture, out var available))
            {
                return available;
            }
        }

        return null;
    }

    /// <summary>Reads the package names of <c>pm list packages</c>.</summary>
    public static IReadOnlySet<string> ParsePackages(string output) =>
        SplitLines(output)
            .Select(line => line.Trim())
            .Where(line => line.StartsWith("package:", StringComparison.Ordinal))
            .Select(line => line["package:".Length..])
            .ToHashSet(StringComparer.Ordinal);

    /// <summary>Reads the feature names of <c>pm list features</c>.</summary>
    public static IReadOnlySet<string> ParseFeatures(string output) =>
        SplitLines(output)
            .Select(line => line.Trim())
            .Where(line => line.StartsWith("feature:", StringComparison.Ordinal))
            .Select(line => line["feature:".Length..].Split('=')[0])
            .ToHashSet(StringComparer.Ordinal);

    private static string[] SplitLines(string output) =>
        output.Replace("\r", string.Empty, StringComparison.Ordinal).Split('\n');

    [GeneratedRegex(@"^\s*(?<name>\S+)\s+(?<type>_adb[\w-]*\._tcp)\.?\s+(?<endpoint>\d{1,3}(\.\d{1,3}){3}:\d{1,5})\s*$")]
    private static partial Regex MdnsLine();

    [GeneratedRegex(@"^\[(?<key>[^\]]+)\]:\s*\[(?<value>[^\]]*)\]\s*$")]
    private static partial Regex GetpropLine();
}

/// <summary>A service announced over mDNS and seen by <c>adb mdns services</c>.</summary>
public sealed record MdnsService(string InstanceName, string ServiceType, AdbEndpoint Endpoint)
{
    /// <summary>Android 11+ wireless debugging, already paired: connect directly.</summary>
    public bool IsConnectService => ServiceType.StartsWith("_adb-tls-connect", StringComparison.Ordinal);

    /// <summary>Android 11+ "Pair device with pairing code" screen is open.</summary>
    public bool IsPairingService => ServiceType.StartsWith("_adb-tls-pairing", StringComparison.Ordinal);
}
