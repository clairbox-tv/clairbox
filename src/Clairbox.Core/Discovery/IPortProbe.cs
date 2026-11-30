using System.Net;
using System.Net.Sockets;

namespace Clairbox.Core.Discovery;

/// <summary>Checks whether a TCP port accepts connections.</summary>
public interface IPortProbe
{
    Task<bool> IsOpenAsync(IPAddress address, int port, TimeSpan timeout, CancellationToken cancellationToken = default);
}

/// <inheritdoc />
public sealed class TcpPortProbe : IPortProbe
{
    public async Task<bool> IsOpenAsync(
        IPAddress address,
        int port,
        TimeSpan timeout,
        CancellationToken cancellationToken = default)
    {
        using var client = new TcpClient(address.AddressFamily);
        using var timeoutSource = CancellationTokenSource.CreateLinkedTokenSource(cancellationToken);
        timeoutSource.CancelAfter(timeout);
        try
        {
            await client.ConnectAsync(address, port, timeoutSource.Token).ConfigureAwait(false);
            return client.Connected;
        }
        catch (OperationCanceledException) when (!cancellationToken.IsCancellationRequested)
        {
            return false;
        }
        catch (SocketException)
        {
            return false;
        }
    }
}
