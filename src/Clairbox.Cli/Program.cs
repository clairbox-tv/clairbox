using System.Runtime.InteropServices;
using System.Text;
using Clairbox.Cli;

try
{
    Console.OutputEncoding = new UTF8Encoding(false);
}
catch (IOException)
{
    // No console to configure (redirected output on some systems): keep the default.
}

var context = CliContext.CreateDefault();
using var cancellation = new CancellationTokenSource();
using var finished = new ManualResetEventSlim();
var presses = 0;

// Ctrl+C, SIGTERM and SIGHUP stop the work, never the closing of network access: the runner closes before it returns.
void Stop()
{
    if (Interlocked.Increment(ref presses) == 1)
    {
        cancellation.Cancel();
    }
    else
    {
        context.Err.WriteLine(Texts.Get(T.ClosingPleaseWait, context.French));
    }
}

Console.CancelKeyPress += (_, e) =>
{
    e.Cancel = true;
    Stop();
};

var registrations = new List<PosixSignalRegistration>();
foreach (var signal in new[] { PosixSignal.SIGTERM, PosixSignal.SIGHUP })
{
    try
    {
        registrations.Add(PosixSignalRegistration.Create(signal, signalContext =>
        {
            signalContext.Cancel = true;
            Stop();

            // Windows ends the process as soon as this handler returns when the console window is closed or the session
            // ends (it waits about 5 s at most): hold it while the runner closes network access.
            if (OperatingSystem.IsWindows())
            {
                finished.Wait(TimeSpan.FromSeconds(20));
            }
        }));
    }
    catch (PlatformNotSupportedException)
    {
        // Not available on this system: Ctrl+C still works.
    }
}

int code;
try
{
    code = await CliRunner.RunAsync(args, context, cancellation.Token).ConfigureAwait(false);
}
finally
{
    finished.Set();
}

foreach (var registration in registrations)
{
    registration.Dispose();
}

return code;
