using Avalonia;
using Avalonia.Headless;
using Avalonia.Skia;
using Clairbox.Desktop;
using Clairbox.Desktop.Tests;

[assembly: AvaloniaTestApplication(typeof(TestAppBuilder))]
// Windows, the culture and the Application are shared state: one test at a time.
[assembly: CollectionBehavior(DisableTestParallelization = true)]

namespace Clairbox.Desktop.Tests;

/// <summary>Real Skia drawing (not the no-op headless drawing), so that captured frames are real pictures.</summary>
public static class TestAppBuilder
{
    public static AppBuilder BuildAvaloniaApp() =>
        AppBuilder.Configure<App>()
            .WithInterFont()
            .UseSkia()
            .UseHeadless(new AvaloniaHeadlessPlatformOptions { UseHeadlessDrawing = false });
}
