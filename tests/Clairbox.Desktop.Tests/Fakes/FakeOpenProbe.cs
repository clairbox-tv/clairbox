using System.Net;
using Clairbox.Core.Discovery;

namespace Clairbox.Desktop.Tests.Fakes;

/// <summary>A port probe that always says the port still answers (a box that did not close).</summary>
internal sealed class FakeOpenProbe : IPortProbe
{
    public Task<bool> IsOpenAsync(IPAddress address, int port, TimeSpan timeout, CancellationToken cancellationToken = default) =>
        Task.FromResult(true);
}
