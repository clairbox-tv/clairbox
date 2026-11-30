using System.Globalization;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.ApplicationLifetimes;
using Avalonia.Markup.Xaml;
using Clairbox.Core.Localization;
using Clairbox.Core.Platform;
using Clairbox.Core.Settings;

namespace Clairbox.Desktop;

public partial class App : Application
{
    /// <summary>Where the settings (today: the language) live, next to the journal and the tools.</summary>
    public static string SettingsPath => AppPaths.SettingsPath;

    public override void Initialize() => AvaloniaXamlLoader.Load(this);

    public override void OnFrameworkInitializationCompleted()
    {
        if (ApplicationLifetime is IClassicDesktopStyleApplicationLifetime desktop)
        {
            // The language picker is the first window; closing it must not end the app before MainWindow exists.
            desktop.ShutdownMode = ShutdownMode.OnExplicitShutdown;
            Start(desktop);
        }

        base.OnFrameworkInitializationCompleted();
    }

    private static async void Start(IClassicDesktopStyleApplicationLifetime desktop)
    {
        var settings = new SettingsStore(SettingsPath);
        var code = settings.LoadLanguage();
        if (code is null)
        {
            var picker = new LanguageWindow(AppLanguages.Preselect(CultureInfo.CurrentUICulture).Code);
            if (!await picker.ShowPickerAsync(null))
            {
                desktop.Shutdown();
                return;
            }

            code = picker.SelectedCode;
            settings.SaveLanguage(code);
        }

        ApplyLanguage(code);
        var window = new MainWindow();
        desktop.MainWindow = window;
        desktop.ShutdownMode = ShutdownMode.OnMainWindowClose;
        window.Show();
    }

    /// <summary>Sets the UI culture of every thread (before any window exists).</summary>
    private static void ApplyLanguage(string code)
    {
        var culture = AppLanguages.Get(code).Culture;
        CultureInfo.CurrentUICulture = culture;
        CultureInfo.DefaultThreadCurrentUICulture = culture;
    }
}
