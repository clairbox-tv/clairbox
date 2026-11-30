using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;

namespace Clairbox.Core.Discovery;

/// <summary>Finds the home networks to scan: private IPv4 addresses of active interfaces, as /24 ranges.</summary>
public static class LocalNetworks
{
    public static IReadOnlyList<IPAddress> CurrentAddresses() =>
        NetworkInterface.GetAllNetworkInterfaces()
            .Where(nic => nic.OperationalStatus == OperationalStatus.Up
                          && nic.NetworkInterfaceType != NetworkInterfaceType.Loopback
                          && nic.NetworkInterfaceType != NetworkInterfaceType.Tunnel)
            .SelectMany(nic => nic.GetIPProperties().UnicastAddresses)
            .Select(unicast => unicast.Address)
            .Where(address => address.AddressFamily == AddressFamily.InterNetwork && IsPrivate(address))
            .Distinct()
            .ToList();

    /// <summary>The 254 host addresses of the /24 that contains <paramref name="address"/>, except itself.</summary>
    public static IEnumerable<IPAddress> NeighboursInSlash24(IPAddress address)
    {
        var bytes = address.GetAddressBytes();
        for (var host = 1; host <= 254; host++)
        {
            if (host == bytes[3])
            {
                continue;
            }

            yield return new IPAddress([bytes[0], bytes[1], bytes[2], (byte)host]);
        }
    }

    /// <summary>RFC 1918 ranges only: the scan never leaves the home network.</summary>
    public static bool IsPrivate(IPAddress address)
    {
        if (address.AddressFamily != AddressFamily.InterNetwork)
        {
            return false;
        }

        var b = address.GetAddressBytes();
        return b[0] == 10
               || (b[0] == 172 && b[1] >= 16 && b[1] <= 31)
               || (b[0] == 192 && b[1] == 168);
    }
}
