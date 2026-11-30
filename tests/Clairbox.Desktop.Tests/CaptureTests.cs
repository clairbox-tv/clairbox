using Avalonia.Controls;
using Avalonia.Headless.XUnit;
using Avalonia.Media.Imaging;
using Avalonia.VisualTree;

namespace Clairbox.Desktop.Tests;

/// <summary>Takes the pictures that are reviewed by eye (folder: CLAIRBOX_SHOTS). They also fail if a window cannot be drawn.</summary>
public class CaptureTests
{
    [AvaloniaTheory]
    [InlineData("en")]
    [InlineData("fr")]
    [InlineData("es")]
    [InlineData("de")]
    [InlineData("ar")]
    [InlineData("zh-Hans")]
    [InlineData("pt-BR")]
    [InlineData("ru")]
    public void Step1_in_every_language(string code)
    {
        Harness.UseCulture(code);
        var (adb, _) = Harness.NewBox();
        var window = Harness.OpenMain(adb, Harness.TempData());
        Harness.Save(window, $"step1-{code}");
        window.Close();
    }

    /// <summary>The README pictures: step 1 with the Fire TV guide open.</summary>
    [AvaloniaTheory]
    [InlineData("en")]
    [InlineData("fr")]
    public void Step1_with_the_fire_tv_guide(string code)
    {
        Harness.UseCulture(code);
        var (adb, _) = Harness.NewBox();
        var window = Harness.OpenMain(adb, Harness.TempData());
        ((RadioButton)window.GuideChoices.Children[0]).IsChecked = true;
        Harness.Settle();
        Harness.Save(window, $"step1-guide-{code}");
        window.Close();
    }

    [AvaloniaTheory]
    [InlineData("en")]
    [InlineData("fr")]
    [InlineData("ar")]
    public async Task Steps_2_to_5_with_a_connected_box(string code)
    {
        Harness.UseCulture(code);
        var (adb, _) = Harness.NewBox();
        var window = Harness.OpenMain(adb, Harness.TempData());

        await Harness.GoToAllowAsync(window);
        Harness.Save(window, $"step2-before-{code}");
        Harness.Click(window.ConnectButton);
        await Harness.WaitUntil(() => window.HasSession && !window.IsBusy);
        Harness.Save(window, $"step2-{code}");

        Harness.Click(window.NextButton);
        await Harness.WaitUntil(() => window.CurrentPage == 2);
        ((RadioButton)window.PackChoices.Children[0]).IsChecked = true;
        Harness.Settle();
        Harness.Save(window, $"step3-{code}");
        window.PageScroll.ScrollToEnd();
        Harness.Save(window, $"step3-bottom-{code}");

        Harness.Click(window.NextButton);
        await Harness.WaitUntil(() => window.CurrentPage == 3);
        Harness.Save(window, $"step4-{code}");
        window.PageScroll.ScrollToEnd();
        Harness.Save(window, $"step4-bottom-{code}");

        ((RadioButton)window.PlayerChoices.Children[^1]).IsChecked = true;
        Harness.Settle();
        Harness.Click(window.NextButton);
        await Harness.WaitUntil(() => window.CurrentPage == 4);
        Harness.Save(window, $"step5-{code}");

        window.Close();
        await Harness.WaitUntil(() => !window.IsVisible);
    }

    [AvaloniaTheory]
    [InlineData("fr")]
    [InlineData("ar")]
    public void Language_window(string code)
    {
        Harness.UseCulture(code);
        var window = new LanguageWindow(code);
        window.Show();
        Harness.Save(window, $"language-{code}");
        window.Close();
    }

    [AvaloniaTheory]
    [InlineData("fr")]
    [InlineData("ar")]
    public void Preview_window(string code)
    {
        Harness.UseCulture(code);
        var images = new List<Bitmap>();
        for (var n = 1; AppAssets.Load($"previews/novaui-{n}.png") is { } image; n++)
        {
            images.Add(image);
        }

        Assert.NotEmpty(images);
        var window = new PreviewWindow("NovaUI", images);
        window.Show();
        Harness.Save(window, $"preview-{code}");
        for (var n = 1; n < images.Count; n++)
        {
            Harness.Click(window.NextButton);
        }

        Harness.Save(window, $"preview-last-{code}");
        window.Close();
    }

    [AvaloniaTheory]
    [InlineData("fr")]
    [InlineData("ar")]
    public void Message_dialog(string code)
    {
        Harness.UseCulture(code);
        var window = new MessageDialog(Resources.Strings.LanguageRestartFailed);
        window.Show();
        Harness.Save(window, $"message-{code}");
        window.Close();
    }

    [AvaloniaTheory]
    [InlineData("fr")]
    [InlineData("ar")]
    public async Task Custom_dns_invalid_then_valid(string code)
    {
        Harness.UseCulture(code);
        var (adb, _) = Harness.NewBox();
        var window = Harness.OpenMain(adb, Harness.TempData());
        await Harness.ConnectAsync(window);
        Harness.Click(window.NextButton);
        await Harness.WaitUntil(() => window.CurrentPage == 2);
        ((RadioButton)window.PackChoices.Children[0]).IsChecked = true;
        var card = window.DnsChoices.Children.OfType<RadioButton>().Last();
        card.IsChecked = true;
        Harness.Settle();
        var host = card.GetVisualDescendants().OfType<TextBox>().Single();

        host.Text = "https://dns.example";
        Harness.Settle();
        window.PageScroll.ScrollToEnd();
        Harness.Save(window, $"dns-invalid-{code}");

        host.Text = "dns.quad9.net";
        Harness.Settle();
        window.PageScroll.ScrollToEnd();
        Harness.Save(window, $"dns-valid-{code}");
        window.Close();
        await Harness.WaitUntil(() => !window.IsVisible);
    }
}
