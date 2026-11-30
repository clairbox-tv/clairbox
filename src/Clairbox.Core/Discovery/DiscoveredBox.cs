using Clairbox.Core.Adb;

namespace Clairbox.Core.Discovery;

/// <summary>How a box was found on the network.</summary>
public enum DiscoverySource
{
    /// <summary>Classic network debugging, TCP port 5555 open (Android TV up to 10, Fire OS).</summary>
    PortScan,

    /// <summary>Android 11+ wireless debugging announced over mDNS, ready to connect.</summary>
    WirelessDebugging,

    /// <summary>Android 11+ pairing screen open on the TV: a 6-digit code is needed.</summary>
    PairingRequested,
}

/// <summary>A candidate box found on the home network.</summary>
public sealed record DiscoveredBox(AdbEndpoint Endpoint, DiscoverySource Source, string? Name);
