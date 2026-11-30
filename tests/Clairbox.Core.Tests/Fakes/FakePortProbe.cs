using System.Net;
using Clairbox.Core.Discovery;

namespace Clairbox.Core.Tests.Fakes;

internal sealed class FakePortProbe : IPortProbe
{
    private readonly Func<IPAddress, int, int, bool> _isOpen;
    private int _calls;

    /// <param name="isOpen">(address, port, call number) → open.</param>
    public FakePortProbe(Func<IPAddress, int, int, bool> isOpen) => _isOpen = isOpen;

    public int Calls => _calls;

    public Task<bool> IsOpenAsync(IPAddress address, int port, TimeSpan timeout, CancellationToken cancellationToken = default) =>
        Task.FromResult(_isOpen(address, port, Interlocked.Increment(ref _calls)));
}
