using Avalonia.Headless;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Headless.XUnit;
using Xunit.Abstractions;

namespace Clairbox.Desktop.Tests;

public class LayoutTests(ITestOutputHelper output)
{
    /// <summary>Opens every page in every language at 1280 x 680; nothing may run under the right (or left) edge.</summary>
    [AvaloniaTheory]
    [InlineData("en")]
    [InlineData("fr")]
    [InlineData("es")]
    [InlineData("de")]
    [InlineData("ar")]
    [InlineData("zh-Hans")]
    [InlineData("pt-BR")]
    [InlineData("ru")]
    public async Task Pages_never_overflow_sideways(string code)
    {
        Harness.UseCulture(code);
        var (adb, _) = Harness.NewBox();
        var window = Harness.OpenMain(adb, Harness.TempData());
        Check(window, 0, code);
        await Harness.ConnectAsync(window);
        Check(window, 1, code);
        Harness.Click(window.NextButton);
        await Harness.WaitUntil(() => window.CurrentPage == 2);
        ((RadioButton)window.PackChoices.Children[0]).IsChecked = true;
        Harness.Settle();
        Check(window, 2, code);
        Harness.Click(window.NextButton);
        await Harness.WaitUntil(() => window.CurrentPage == 3);
        Check(window, 3, code);
        ((RadioButton)window.PlayerChoices.Children[^1]).IsChecked = true;
        Harness.Settle();
        Harness.Click(window.NextButton);
        await Harness.WaitUntil(() => window.CurrentPage == 4);
        Check(window, 4, code);
        window.Close();
        await Harness.WaitUntil(() => !window.IsVisible);
    }

    /// <summary>Step 3 at the default size, with the first pack chosen and the custom list folded: no vertical scrolling.</summary>
    [AvaloniaTheory]
    [InlineData("en")]
    [InlineData("fr")]
    [InlineData("es")]
    [InlineData("de")]
    [InlineData("ar")]
    [InlineData("zh-Hans")]
    [InlineData("pt-BR")]
    [InlineData("ru")]
    public async Task Step3_fits_without_vertical_scroll(string code)
    {
        Harness.UseCulture(code);
        var (adb, _) = Harness.NewBox();
        var window = Harness.OpenMain(adb, Harness.TempData());
        await Harness.ConnectAsync(window);
        Harness.Click(window.NextButton);
        await Harness.WaitUntil(() => window.CurrentPage == 2);
        ((RadioButton)window.PackChoices.Children[0]).IsChecked = true;
        Harness.Settle();
        var scroll = window.PageScroll;
        output.WriteLine($"{code} step 3: viewport height={scroll.Viewport.Height} content height={scroll.Extent.Height} page needs={window.PackPage.DesiredSize.Height}");
        Assert.True(
            scroll.Extent.Height <= scroll.Viewport.Height + 0.5,
            $"{code} step 3: content {scroll.Extent.Height} is taller than the viewport {scroll.Viewport.Height}.");
        // The page stretches to the viewport, so also check what its columns really ask for (the page margin is 4 + 8, on its parent).
        var margin = ((Control)window.PackPage.Parent!).Margin.Top + ((Control)window.PackPage.Parent!).Margin.Bottom;
        Assert.True(
            window.PackPage.DesiredSize.Height + margin <= scroll.Viewport.Height + 0.5,
            $"{code} step 3: the columns need {window.PackPage.DesiredSize.Height + margin}, the viewport is {scroll.Viewport.Height}.");
        window.Close();
        await Harness.WaitUntil(() => !window.IsVisible);
    }

    /// <summary>A very wide window: the page content stops at its maximum width and stays centred next to the sidebar.</summary>
    [AvaloniaFact]
    public async Task Wide_window_limits_and_centres_the_page_content()
    {
        Harness.UseCulture("en");
        var (adb, _) = Harness.NewBox();
        var window = new MainWindow(adb, new Clairbox.Core.Tests.Fakes.FakePortProbe((_, _, _) => false), Harness.TempData())
        {
            Width = 2200,
            Height = 1000,
        };
        window.Show();
        Harness.Settle();
        await Harness.ConnectAsync(window);
        Harness.Click(window.NextButton);
        await Harness.WaitUntil(() => window.CurrentPage == 2);
        ((RadioButton)window.PackChoices.Children[0]).IsChecked = true;
        Harness.Settle();
        Harness.Save(window, "wide-step3-en");

        var max = Tokens.Get<double>("PageContentMaxWidth");
        var page = window.PackPage;
        Assert.True(page.Bounds.Width <= max + 0.5, $"The page is {page.Bounds.Width} wide, more than {max}.");
        var left = page.TranslatePoint(default, window)!.Value.X;
        var right = window.Bounds.Width - (left + page.Bounds.Width);
        var sidebar = window.TitleText.TranslatePoint(default, window)!.Value.X;
        Assert.True(sidebar < 100, "The sidebar stays on the left edge.");
        // Centred in the space right of the sidebar (236 wide): the free space on both sides is the same.
        var free = left - Tokens.Get<double>("SidebarWidth");
        Assert.InRange(free - right, -1, 1);
        window.Close();
        await Harness.WaitUntil(() => !window.IsVisible);
    }

    private void Check(MainWindow window, int page, string code)
    {
        Harness.Settle();
        var scroll = window.PageScroll;
        output.WriteLine($"{code} page {page + 1}: viewport={scroll.Viewport.Width}x{scroll.Viewport.Height} extent={scroll.Extent.Width}x{scroll.Extent.Height}");
        Assert.True(
            scroll.Extent.Width <= scroll.Viewport.Width + 0.5,
            $"{code} page {page + 1}: content {scroll.Extent.Width} is wider than the viewport {scroll.Viewport.Width}.");
    }

    [AvaloniaFact]
    public void Arabic_reads_right_to_left_and_french_left_to_right()
    {
        double SidebarX(MainWindow w) => w.TitleText.TranslatePoint(default, w)!.Value.X;
        double BackX(MainWindow w) => w.BackButton.TranslatePoint(default, w)!.Value.X;
        double NextX(MainWindow w) => w.NextButton.TranslatePoint(default, w)!.Value.X;

        Harness.UseCulture("ar");
        var (adb, _) = Harness.NewBox();
        var ar = Harness.OpenMain(adb, Harness.TempData());
        Assert.True(SidebarX(ar) > Harness.Width / 2, "Arabic: the sidebar is on the right.");
        Assert.True(BackX(ar) > NextX(ar), "Arabic: Back is on the right of Next.");
        ar.Close();

        Harness.UseCulture("fr");
        var fr = Harness.OpenMain(adb, Harness.TempData());
        Assert.True(SidebarX(fr) < Harness.Width / 2, "French: the sidebar is on the left.");
        Assert.True(BackX(fr) < NextX(fr), "French: Back is on the left of Next.");
        fr.Close();
    }

    /// <summary>No looping: Previous is off on the first picture, Next on the last, and the arrow keys stop there.</summary>
    [AvaloniaFact]
    public void Preview_window_stops_at_both_ends()
    {
        Harness.UseCulture("en");
        var window = new PreviewWindow("NovaUI", [AppAssets.Load("previews/novaui-1.png")!, AppAssets.Load("previews/novaui-2.png")!, AppAssets.Load("previews/novaui-3.png")!]);
        window.Show();
        Harness.Settle();
        Assert.False(window.PreviousButton.IsEnabled);
        Assert.True(window.NextButton.IsEnabled);
        window.KeyPressQwerty(Avalonia.Input.PhysicalKey.ArrowLeft, Avalonia.Input.RawInputModifiers.None);
        Harness.Settle();
        Assert.Equal("1 / 3", window.CounterText.Text);
        Harness.Click(window.NextButton);
        Assert.True(window.PreviousButton.IsEnabled);
        window.KeyPressQwerty(Avalonia.Input.PhysicalKey.ArrowRight, Avalonia.Input.RawInputModifiers.None);
        Harness.Settle();
        Assert.Equal("3 / 3", window.CounterText.Text);
        Assert.False(window.NextButton.IsEnabled);
        window.KeyPressQwerty(Avalonia.Input.PhysicalKey.ArrowRight, Avalonia.Input.RawInputModifiers.None);
        Harness.Settle();
        Assert.Equal("3 / 3", window.CounterText.Text);
        window.Close();
    }

    [AvaloniaTheory]
    [InlineData("fr", false)]
    [InlineData("ar", true)]
    public void Preview_window_follows_the_reading_direction(string code, bool rightToLeft)
    {
        Harness.UseCulture(code);
        var window = new PreviewWindow("NovaUI", [AppAssets.Load("previews/novaui-1.png")!, AppAssets.Load("previews/novaui-2.png")!]);
        window.Show();
        Harness.Settle();
        Assert.Equal(rightToLeft, window.FlowDirection == Avalonia.Media.FlowDirection.RightToLeft);
        var previous = window.PreviousButton.TranslatePoint(default, window)!.Value.X;
        var close = window.CloseButton.TranslatePoint(default, window)!.Value.X;
        Assert.Equal(rightToLeft, previous > close);
        window.Close();
    }
}
