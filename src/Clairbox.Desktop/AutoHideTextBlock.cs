using Avalonia;
using Avalonia.Controls;

namespace Clairbox.Desktop;

/// <summary>
/// A text block that takes no room while its text is empty, so that cards show no blank gap before anything has run
/// (status lines, results, hints). It is styled like a plain TextBlock.
/// </summary>
public sealed class AutoHideTextBlock : TextBlock
{
    public AutoHideTextBlock() => IsVisible = false;

    protected override Type StyleKeyOverride => typeof(TextBlock);

    protected override void OnPropertyChanged(AvaloniaPropertyChangedEventArgs change)
    {
        base.OnPropertyChanged(change);
        if (change.Property == TextProperty)
        {
            IsVisible = !string.IsNullOrEmpty(Text);
        }
    }
}
