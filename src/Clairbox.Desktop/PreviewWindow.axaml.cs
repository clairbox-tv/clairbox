using System.Globalization;
using Avalonia.Automation;
using Avalonia.Controls;
using Avalonia.Input;
using Avalonia.Interactivity;
using Avalonia.Media.Imaging;
using Avalonia.Threading;
using Clairbox.Desktop.Resources;

namespace Clairbox.Desktop;

/// <summary>Reduced screenshots of an app, shown one at a time (no looping). Keyboard: Left/Right change, Esc closes.</summary>
public partial class PreviewWindow : Window
{
    private readonly string _appName;
    private readonly IReadOnlyList<Bitmap> _images;
    private int _index;

    public PreviewWindow()
        : this(string.Empty, [])
    {
    }

    public PreviewWindow(string appName, IReadOnlyList<Bitmap> images)
    {
        InitializeComponent();

        // A standalone window does not inherit the main window's reading direction: Arabic reads right to left here too.
        FlowDirection = Clairbox.Core.Localization.AppLanguages.IsRightToLeft(CultureInfo.CurrentUICulture)
            ? Avalonia.Media.FlowDirection.RightToLeft
            : Avalonia.Media.FlowDirection.LeftToRight;
        _appName = appName;
        _images = images;
        Title = Format(Strings.PreviewTitle, appName);
        PreviousButton.Content = Strings.PreviewPrevious;
        NextButton.Content = Strings.PreviewNext;
        CloseButton.Content = Strings.PreviewClose;
        HintText.Text = Strings.PreviewHint;
        ShowImage(0);
        AddHandler(KeyDownEvent, OnPreviewKeyDown, RoutingStrategies.Tunnel);
        Opened += (_, _) => Dispatcher.UIThread.Post(() => CloseButton.Focus());
    }

    private void OnPreviewKeyDown(object? sender, KeyEventArgs e)
    {
        // The arrows follow the screen: right to left, the Previous button is on the right.
        var forward = FlowDirection == Avalonia.Media.FlowDirection.RightToLeft ? Key.Left : Key.Right;
        var backward = FlowDirection == Avalonia.Media.FlowDirection.RightToLeft ? Key.Right : Key.Left;
        if (e.Key == forward)
        {
            ShowImage(_index + 1);
            e.Handled = true;
        }
        else if (e.Key == backward)
        {
            ShowImage(_index - 1);
            e.Handled = true;
        }
    }

    private void ShowImage(int index)
    {
        if (_images.Count == 0)
        {
            return;
        }

        // No looping: Previous is off on the first picture and Next on the last one; the arrow keys stop there too.
        _index = Math.Clamp(index, 0, _images.Count - 1);
        ShotImage.Source = _images[_index];
        CounterText.Text = Format(Strings.PreviewCounter, _index + 1, _images.Count);
        AutomationProperties.SetName(
            ShotImage,
            Format(Strings.PreviewImageName, _appName, _index + 1, _images.Count));
        var focused = TopLevel.GetTopLevel(this)?.FocusManager?.GetFocusedElement();
        PreviousButton.IsEnabled = _index > 0;
        NextButton.IsEnabled = _index < _images.Count - 1;
        if ((ReferenceEquals(focused, PreviousButton) && !PreviousButton.IsEnabled)
            || (ReferenceEquals(focused, NextButton) && !NextButton.IsEnabled))
        {
            // A disabled button cannot keep the focus: Close takes it, so the keyboard keeps working.
            CloseButton.Focus();
        }
    }

    private static string Format(string template, params object[] args) =>
        string.Format(CultureInfo.CurrentCulture, template, args);

    private void OnPreviousClick(object? sender, RoutedEventArgs e) => ShowImage(_index - 1);

    private void OnNextClick(object? sender, RoutedEventArgs e) => ShowImage(_index + 1);

    private void OnCloseClick(object? sender, RoutedEventArgs e) => Close();
}
