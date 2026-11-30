using System.ComponentModel;
using System.Diagnostics;

namespace Clairbox.Desktop;

/// <summary>Starts a fresh copy of the app (used after a language change).</summary>
internal static class AppRestarter
{
    /// <summary>
    /// Starts a new instance with the same arguments. Under <c>dotnet run</c> or <c>dotnet Clairbox.dll</c> the process
    /// path is the dotnet host, so the entry assembly is passed to it again. False when no new instance could be
    /// started: the caller then asks the user to open the app again by hand.
    /// </summary>
    public static bool TryStartNewInstance()
    {
        var path = Environment.ProcessPath;
        if (string.IsNullOrEmpty(path))
        {
            return false;
        }

        // [0] is the program (the app host, or the entry .dll under the dotnet host), then the real arguments.
        var args = Environment.GetCommandLineArgs();
        var info = new ProcessStartInfo(path) { UseShellExecute = false };
        if (string.Equals(Path.GetFileNameWithoutExtension(path), "dotnet", StringComparison.OrdinalIgnoreCase))
        {
            if (args.Length == 0 || !args[0].EndsWith(".dll", StringComparison.OrdinalIgnoreCase))
            {
                return false;
            }

            foreach (var argument in args)
            {
                info.ArgumentList.Add(argument);
            }
        }
        else
        {
            foreach (var argument in args.Skip(1))
            {
                info.ArgumentList.Add(argument);
            }
        }

        try
        {
            using var started = Process.Start(info);
            return started is not null;
        }
        catch (Exception ex) when (ex is Win32Exception or InvalidOperationException or IOException)
        {
            return false;
        }
    }
}
