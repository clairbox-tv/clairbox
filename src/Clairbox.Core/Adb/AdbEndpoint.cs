using System.Globalization;
using System.Net;

namespace Clairbox.Core.Adb;

/// <summary>A network ADB endpoint (IP address and port).</summary>
public sealed record AdbEndpoint(IPAddress Address, int Port)
{
    public const int ClassicPort = 5555;

    public override string ToString() =>
        Address.AddressFamily == System.Net.Sockets.AddressFamily.InterNetworkV6
            ? $"[{Address}]:{Port.ToString(CultureInfo.InvariantCulture)}"
            : $"{Address}:{Port.ToString(CultureInfo.InvariantCulture)}";

    /// <summary>Parses "192.168.1.20", "192.168.1.20:37099" (IPv4 only for now).</summary>
    public static bool TryParse(string? text, out AdbEndpoint? endpoint)
    {
        endpoint = null;
        if (string.IsNullOrWhiteSpace(text))
        {
            return false;
        }

        var trimmed = text.Trim();
        var port = ClassicPort;
        var host = trimmed;
        var colon = trimmed.LastIndexOf(':');
        if (colon > 0 && trimmed.IndexOf(':', StringComparison.Ordinal) == colon)
        {
            host = trimmed[..colon];
            if (!int.TryParse(trimmed[(colon + 1)..], NumberStyles.None, CultureInfo.InvariantCulture, out port)
                || port is < 1 or > 65535)
            {
                return false;
            }
        }

        if (!IPAddress.TryParse(host, out var address)
            || address.AddressFamily != System.Net.Sockets.AddressFamily.InterNetwork
            || host.Split('.').Length != 4)
        {
            return false;
        }

        endpoint = new AdbEndpoint(address, port);
        return true;
    }
}
