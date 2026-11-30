namespace Clairbox.Core.Processes;

/// <summary>Runs an executable with a fixed argument list (never through a shell).</summary>
public interface IProcessRunner
{
    Task<ProcessResult> RunAsync(
        string executable,
        IReadOnlyList<string> arguments,
        TimeSpan timeout,
        CancellationToken cancellationToken = default);
}
