using Avalonia.Controls;
using Avalonia.Interactivity;
using Clairbox.Desktop.Resources;

namespace Clairbox.Desktop;

/// <summary>A small modal message with an OK button (what a system message box was on Windows).</summary>
public partial class MessageDialog : Window
{
    public MessageDialog()
        : this(string.Empty)
    {
    }

    public MessageDialog(string message)
    {
        InitializeComponent();

        // A standalone window does not inherit the main window's reading direction: Arabic reads right to left here too.
        FlowDirection = Clairbox.Core.Localization.AppLanguages.IsRightToLeft(System.Globalization.CultureInfo.CurrentUICulture)
            ? Avalonia.Media.FlowDirection.RightToLeft
            : Avalonia.Media.FlowDirection.LeftToRight;
        Width = Tokens.Get<double>("DialogWidth");
        Title = Strings.WindowTitle;
        MessageText.Text = message;
        OkButton.Content = Strings.PreviewClose;
    }

    /// <summary>Shows the message above <paramref name="owner"/> and returns once it is closed.</summary>
    public static Task ShowAsync(Window owner, string message) => new MessageDialog(message).ShowDialog(owner);

    private void OnOkClick(object? sender, RoutedEventArgs e) => Close();
}
