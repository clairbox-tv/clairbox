using System.Globalization;
using Avalonia.Controls;
using Avalonia.Headless;
using Avalonia.Interactivity;
using Avalonia.Threading;
using Clairbox.Core.Tests.Fakes;

namespace Clairbox.Desktop.Tests;

/// <summary>Opens windows on a fake box, drives them like a user and saves what they look like.</summary>
internal static class Harness
{
    public const int Width = 1280;
    public const int Height = 680;

    /// <summary>The folder of the screenshots (override with CLAIRBOX_SHOTS).</summary>
    public static string ShotsDirectory { get; } = Environment.GetEnvironmentVariable("CLAIRBOX_SHOTS")
        ?? Path.Combine(Path.GetTempPath(), "clairbox-ui-shots");

    public static readonly string[] Languages = ["en", "fr", "es", "de", "ar", "zh-Hans", "pt-BR", "ru"];

    /// <summary>A Google TV box that answers like the real one for what the profile reads.</summary>
    public static (RecordingBox Adb, FakeBox Box) NewBox()
    {
        var box = new FakeBox();
        box.Props["ro.product.manufacturer"] = "Xiaomi";
        box.Props["ro.product.model"] = "Mi Box S";
        box.Props["ro.product.device"] = "augustus";
        box.Props["ro.build.version.release"] = "11";
        box.Props["ro.build.version.sdk"] = "30";
        box.Installed.Add("com.android.vending");
        box.Installed.Add("com.google.android.apps.tv.launcherx");
        box.Features.Add("android.software.leanback");
        return (new RecordingBox(box), box);
    }

    public static string TempData() => Directory.CreateTempSubdirectory("clairbox-ui").FullName;

    public static void UseCulture(string code)
    {
        var culture = CultureInfo.GetCultureInfo(code);
        CultureInfo.CurrentUICulture = culture;
        CultureInfo.DefaultThreadCurrentUICulture = culture;
    }

    /// <summary>A window of the fake size, shown and laid out. <paramref name="adb"/> null: no tools yet.</summary>
    public static MainWindow OpenMain(RecordingBox? adb, string data, Clairbox.Core.Discovery.IPortProbe? probe = null)
    {
        var window = new MainWindow(adb, probe ?? new FakePortProbe((_, _, _) => false), data)
        {
            Width = Width,
            Height = Height,
            MinWidth = Width,
            MinHeight = Height,
        };
        window.Show();
        Settle();
        return window;
    }

    public static void Settle()
    {
        Dispatcher.UIThread.RunJobs();
        AvaloniaHeadlessPlatform.ForceRenderTimerTick();
        Dispatcher.UIThread.RunJobs();
    }

    public static async Task WaitUntil(Func<bool> condition, int milliseconds = 10000)
    {
        var end = DateTime.UtcNow.AddMilliseconds(milliseconds);
        while (!condition())
        {
            Assert.True(DateTime.UtcNow < end, "Timed out waiting for the window.");
            await Task.Delay(10);
            Settle();
        }
    }

    public static void Click(Button button)
    {
        Assert.True(button.IsEnabled && button.IsVisible, $"{button.Name} cannot be clicked.");
        button.RaiseEvent(new RoutedEventArgs(Button.ClickEvent));
        Settle();
    }

    /// <summary>Step 1 to 2: the address is typed, Next is pressed.</summary>
    public static async Task GoToAllowAsync(MainWindow window, string address = "192.168.1.50:5555")
    {
        window.AddressBox.Text = address;
        Settle();
        Click(window.NextButton);
        await WaitUntil(() => window.CurrentPage == 1 && !window.IsBusy);
    }

    /// <summary>The user connects (step 2): the session comes from the fake box.</summary>
    public static async Task ConnectAsync(MainWindow window)
    {
        await GoToAllowAsync(window);
        Click(window.ConnectButton);
        await WaitUntil(() => window.HasSession && !window.IsBusy);
    }

    /// <summary>Step 2 to 3 (first pack chosen), then step 3 to 4.</summary>
    public static async Task ReachPlayerAsync(MainWindow window)
    {
        Click(window.NextButton);
        await WaitUntil(() => window.CurrentPage == 2);
        ((RadioButton)window.PackChoices.Children[0]).IsChecked = true;
        Settle();
        Click(window.NextButton);
        await WaitUntil(() => window.CurrentPage == 3);
    }

    public static void Save(TopLevel window, string name)
    {
        Settle();
        var frame = window.CaptureRenderedFrame() ?? throw new InvalidOperationException("No frame captured.");
        Directory.CreateDirectory(ShotsDirectory);
        frame.Save(Path.Combine(ShotsDirectory, name + ".png"));
    }
}
