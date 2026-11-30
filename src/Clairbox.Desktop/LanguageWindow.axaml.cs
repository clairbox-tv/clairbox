using System.Globalization;
using Avalonia.Controls;
using Avalonia.Input;
using Avalonia.Interactivity;
using Avalonia.Media;
using Avalonia.Threading;
using Clairbox.Core.Localization;
using Clairbox.Desktop.Resources;

namespace Clairbox.Desktop;

/// <summary>
/// "Choose your language": shown at the first launch and from the sidebar. Each language is written in itself. The
/// window's own texts and reading direction follow the highlighted language (as far as it is translated).
/// </summary>
public partial class LanguageWindow : Window
{
    private readonly CultureInfo _original = CultureInfo.CurrentUICulture;

    public LanguageWindow()
        : this(AppLanguages.English)
    {
    }

    public LanguageWindow(string preselected)
    {
        InitializeComponent();
        Width = Tokens.Get<double>("LanguageWindowWidth");
        if (AppAssets.Load("clairbox-logo.png") is { } logo)
        {
            LogoImage.Source = logo;
            LogoImage.IsVisible = true;
        }

        foreach (var language in AppLanguages.All)
        {
            // Each name flows in its own direction.
            LanguageList.Items.Add(new ListBoxItem
            {
                Content = language.NativeName,
                Tag = language,
                FlowDirection = language.IsRightToLeft ? FlowDirection.RightToLeft : FlowDirection.LeftToRight,
            });
        }

        SelectedCode = AppLanguages.Get(preselected).Code;
        LanguageList.SelectedIndex = AppLanguages.All.ToList().FindIndex(l => l.Code == SelectedCode);
        Opened += (_, _) => Dispatcher.UIThread.Post(() => LanguageList.ContainerFromIndex(LanguageList.SelectedIndex)?.Focus());
    }

    /// <summary>The code of the language the user continued with.</summary>
    public string SelectedCode { get; private set; }

    /// <summary>True once the user chose Continue (closing the window another way leaves it false).</summary>
    public bool Confirmed { get; private set; }

    /// <summary>Shows the picker (modal above <paramref name="owner"/> when there is one) and says whether the user continued.</summary>
    public async Task<bool> ShowPickerAsync(Window? owner)
    {
        if (owner is not null)
        {
            await ShowDialog(owner);
            return Confirmed;
        }

        var closed = new TaskCompletionSource();
        Closed += (_, _) => closed.TrySetResult();
        Show();
        await closed.Task;
        return Confirmed;
    }

    private void OnSelectionChanged(object? sender, SelectionChangedEventArgs e)
    {
        if (LanguageList.SelectedItem is not ListBoxItem { Tag: AppLanguage language })
        {
            return;
        }

        SelectedCode = language.Code;
        CultureInfo.CurrentUICulture = language.Culture;
        FlowDirection = language.IsRightToLeft ? FlowDirection.RightToLeft : FlowDirection.LeftToRight;
        Title = Strings.LanguageTitle;
        BrandText.Text = Strings.WindowTitle;
        TitleText.Text = Strings.LanguageTitle;
        HelpText.Text = Strings.LanguageHelp;
        ContinueButton.Content = Strings.LanguageContinue;
    }

    private void OnContinueClick(object? sender, RoutedEventArgs e) => Continue();

    private void OnDoubleClick(object? sender, TappedEventArgs e)
    {
        if (LanguageList.SelectedItem is not null)
        {
            Continue();
        }
    }

    private void Continue()
    {
        Confirmed = true;
        Close();
    }

    protected override void OnClosed(EventArgs e)
    {
        // The preview changed the UI culture: always put the caller's back. The caller applies SelectedCode itself
        // (at start-up before MainWindow exists, or by saving it and restarting the app).
        CultureInfo.CurrentUICulture = _original;

        base.OnClosed(e);
    }
}
