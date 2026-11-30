using Avalonia.Controls;
using Avalonia.Headless;
using Avalonia.Headless.XUnit;
using Avalonia.Input;
using Avalonia.VisualTree;
using Clairbox.Desktop.Resources;

namespace Clairbox.Desktop.Tests;

/// <summary>What the window does, on a fake box: no adb, no network, no device.</summary>
public class BehaviorTests
{
    private const string Serial = "192.168.1.50:5555";

    [AvaloniaFact]
    public void Next_is_blocked_on_step_1_until_a_box_is_chosen()
    {
        Harness.UseCulture("en");
        var (adb, _) = Harness.NewBox();
        var window = Harness.OpenMain(adb, Harness.TempData());

        Assert.False(window.NextButton.IsEnabled);
        Assert.Equal(Strings.HintFind, window.NextHintText.Text);

        window.AddressBox.Text = "not an address";
        Harness.Settle();
        Assert.False(window.NextButton.IsEnabled);

        window.AddressBox.Text = Serial;
        Harness.Settle();
        Assert.True(window.NextButton.IsEnabled);

        window.AddressBox.Text = string.Empty;
        Harness.Settle();
        Assert.False(window.NextButton.IsEnabled);
        window.Close();
    }

    [AvaloniaFact]
    public async Task Next_is_blocked_on_step_2_until_connected()
    {
        Harness.UseCulture("en");
        var (adb, _) = Harness.NewBox();
        var window = Harness.OpenMain(adb, Harness.TempData());
        await Harness.GoToAllowAsync(window);

        Assert.False(window.NextButton.IsEnabled);
        Harness.Click(window.ConnectButton);
        await Harness.WaitUntil(() => window.HasSession && !window.IsBusy);
        Assert.True(window.NextButton.IsEnabled);
        window.Close();
        await Harness.WaitUntil(() => !window.IsVisible);
    }

    [AvaloniaFact]
    public async Task Next_waits_for_a_valid_custom_dns_name()
    {
        Harness.UseCulture("en");
        var (adb, _) = Harness.NewBox();
        var window = Harness.OpenMain(adb, Harness.TempData());
        await Harness.ConnectAsync(window);
        Harness.Click(window.NextButton);
        await Harness.WaitUntil(() => window.CurrentPage == 2);

        // No pack yet: blocked, with the pack hint.
        Assert.False(window.NextButton.IsEnabled);
        Assert.Equal(Strings.HintPack, window.NextHintText.Text);
        ((RadioButton)window.PackChoices.Children[0]).IsChecked = true;
        Harness.Settle();
        Assert.True(window.NextButton.IsEnabled);

        var card = window.DnsChoices.Children.OfType<RadioButton>().Last();
        var host = card.GetVisualDescendants().OfType<TextBox>().Single();
        Assert.False(host.IsEnabled);
        card.IsChecked = true;
        Harness.Settle();
        Assert.True(host.IsEnabled);

        // Chosen but empty.
        Assert.False(window.NextButton.IsEnabled);
        Assert.Equal(Strings.HintDnsCustom, window.NextHintText.Text);

        foreach (var wrong in new[] { "https://dns.example", "dns.example/path", "192.168.1.1", "bad name.net", "nodots", "-a.example" })
        {
            host.Text = wrong;
            Harness.Settle();
            Assert.False(window.NextButton.IsEnabled);
            Assert.Equal(Strings.HintDnsCustom, window.NextHintText.Text);
        }

        host.Text = "https://dns.example";
        Harness.Settle();
        var message = card.GetVisualDescendants().OfType<TextBlock>().Single(block => block.Text == Strings.DnsHostNotJustName);
        Assert.True(message.IsVisible);

        host.Text = "dns.quad9.net";
        Harness.Settle();
        Assert.True(window.NextButton.IsEnabled);
        Assert.False(message.IsVisible);

        // Another DNS option frees Next again, whatever the field holds.
        host.Text = "bad name";
        Harness.Settle();
        Assert.False(window.NextButton.IsEnabled);
        window.DnsChoices.Children.OfType<RadioButton>().First().IsChecked = true;
        Harness.Settle();
        Assert.True(window.NextButton.IsEnabled);
        window.Close();
        await Harness.WaitUntil(() => !window.IsVisible);
    }

    [AvaloniaFact]
    public async Task Focus_never_lands_on_Run_after_Next()
    {
        Harness.UseCulture("en");
        var (adb, _) = Harness.NewBox();
        var window = Harness.OpenMain(adb, Harness.TempData());
        await Harness.ConnectAsync(window);
        Harness.Click(window.NextButton);
        await Harness.WaitUntil(() => window.CurrentPage == 2);
        ((RadioButton)window.PackChoices.Children[0]).IsChecked = true;
        Harness.Settle();
        Harness.Click(window.NextButton);
        await Harness.WaitUntil(() => window.CurrentPage == 3);
        ((RadioButton)window.PlayerChoices.Children[^1]).IsChecked = true;
        Harness.Settle();

        // Next focused (as after a keyboard use), then pressed: the page of Run must not take the focus.
        window.NextButton.Focus();
        Harness.Click(window.NextButton);
        await Harness.WaitUntil(() => window.CurrentPage == 4);
        Assert.True(window.RunButton.IsVisible && window.RunButton.IsEnabled);
        for (var i = 0; i < 5; i++)
        {
            await Task.Delay(20);
            Harness.Settle();
            Assert.NotSame(window.RunButton, window.FocusManager?.GetFocusedElement());
        }

        Assert.DoesNotContain(adb.Calls, call => call.Contains("disable-user", StringComparison.Ordinal));
        window.Close();
        await Harness.WaitUntil(() => !window.IsVisible);
    }

    /// <summary>A box with no store: the install steps are "not available", not "already done", and the final message says so.</summary>
    [AvaloniaFact]
    public async Task Run_says_which_items_are_not_available_on_the_box()
    {
        Harness.UseCulture("en");
        var (adb, box) = Harness.NewBox();
        box.NoStoreApp = true;
        var window = Harness.OpenMain(adb, Harness.TempData());
        await Harness.ConnectAsync(window);
        Harness.Click(window.NextButton);
        await Harness.WaitUntil(() => window.CurrentPage == 2);
        ((RadioButton)window.PackChoices.Children[0]).IsChecked = true;
        Harness.Settle();
        Harness.Click(window.NextButton);
        await Harness.WaitUntil(() => window.CurrentPage == 3);
        ((RadioButton)window.PlayerChoices.Children[^1]).IsChecked = true;
        Harness.Settle();
        Harness.Click(window.NextButton);
        await Harness.WaitUntil(() => window.CurrentPage == 4);

        Harness.Click(window.RunButton);
        await Harness.WaitUntil(() => !window.IsBusy && window.RunStatusText.Text?.Length > 0);
        Harness.Save(window, "step5-unavailable-en");
        Assert.Contains("not available on this box", window.ResultsText.Text, StringComparison.Ordinal);
        Assert.DoesNotContain("already", window.ResultsText.Text, StringComparison.OrdinalIgnoreCase);
        Assert.Equal(Strings.RunDonePartial, window.RunStatusText.Text);
        Assert.NotEqual(Strings.RunDone, window.RunStatusText.Text);
        window.Close();
        await Harness.WaitUntil(() => !window.IsVisible);
    }

    [AvaloniaFact]
    public async Task Navigation_is_blocked_while_a_job_runs()
    {
        Harness.UseCulture("en");
        var (adb, _) = Harness.NewBox();
        var window = Harness.OpenMain(adb, Harness.TempData());
        await Harness.ConnectAsync(window);
        Harness.Click(window.NextButton);
        await Harness.WaitUntil(() => window.CurrentPage == 2);
        ((RadioButton)window.PackChoices.Children[0]).IsChecked = true;
        Harness.Settle();
        Harness.Click(window.NextButton);
        await Harness.WaitUntil(() => window.CurrentPage == 3);
        ((RadioButton)window.PlayerChoices.Children[^1]).IsChecked = true;
        Harness.Settle();
        Harness.Click(window.NextButton);
        await Harness.WaitUntil(() => window.CurrentPage == 4);
        Assert.True(window.BackButton.IsEnabled);

        adb.ShellGate = new TaskCompletionSource();
        Harness.Click(window.RunButton);
        await Harness.WaitUntil(() => window.IsBusy);

        Assert.False(window.BackButton.IsEnabled);
        Assert.False(window.LanguageButton.IsEnabled);
        var stepper = window.StepperPanel.Children.OfType<Button>().ToList();
        Assert.All(stepper, step => Assert.False(step.IsEnabled));

        // A click that slips through (keyboard, automation) does nothing either.
        stepper[0].RaiseEvent(new Avalonia.Interactivity.RoutedEventArgs(Button.ClickEvent));
        window.BackButton.RaiseEvent(new Avalonia.Interactivity.RoutedEventArgs(Button.ClickEvent));
        Harness.Settle();
        Assert.Equal(4, window.CurrentPage);

        adb.ShellGate.SetResult();
        adb.ShellGate = null;
        await Harness.WaitUntil(() => !window.IsBusy);
        window.Close();
        await Harness.WaitUntil(() => !window.IsVisible);
    }

    [AvaloniaFact]
    public async Task Navigation_is_blocked_while_connecting()
    {
        Harness.UseCulture("en");
        var (adb, _) = Harness.NewBox();
        var window = Harness.OpenMain(adb, Harness.TempData());
        await Harness.GoToAllowAsync(window);

        adb.ShellGate = new TaskCompletionSource();
        Harness.Click(window.ConnectButton);
        await Harness.WaitUntil(() => window.IsBusy);
        Assert.False(window.BackButton.IsEnabled);
        Assert.False(window.NextButton.IsEnabled);
        Assert.False(window.LanguageButton.IsEnabled);

        adb.ShellGate.SetResult();
        adb.ShellGate = null;
        await Harness.WaitUntil(() => window.HasSession && !window.IsBusy);
        window.Close();
        await Harness.WaitUntil(() => !window.IsVisible);
    }

    [AvaloniaTheory]
    [InlineData(true)]
    [InlineData(false)]
    public async Task Closing_the_window_with_a_session_closes_the_access(bool turnOffDebugging)
    {
        Harness.UseCulture("en");
        var (adb, _) = Harness.NewBox();
        var window = Harness.OpenMain(adb, Harness.TempData());
        await Harness.ConnectAsync(window);
        window.TurnOffDebuggingBox.IsChecked = turnOffDebugging;
        var closed = false;
        window.Closed += (_, _) => closed = true;
        adb.Calls.Clear();

        window.Close();
        await Harness.WaitUntil(() => closed);

        Assert.Contains("shell settings put global adb_wifi_enabled 0", adb.Calls);
        Assert.Equal(turnOffDebugging, adb.Calls.Contains("shell settings put global adb_enabled 0"));
        Assert.Equal(!turnOffDebugging, adb.Calls.Contains("usb"));
        Assert.Equal($"disconnect {Serial}", adb.Calls[^1]);
        Assert.False(window.HasSession);
    }

    [AvaloniaFact]
    public async Task Closing_the_window_without_a_session_sends_nothing()
    {
        Harness.UseCulture("en");
        var (adb, _) = Harness.NewBox();
        var window = Harness.OpenMain(adb, Harness.TempData());
        await Harness.GoToAllowAsync(window);
        var closed = false;
        window.Closed += (_, _) => closed = true;
        adb.Calls.Clear();

        window.Close();
        await Harness.WaitUntil(() => closed);

        Assert.Empty(adb.Calls);
    }

    [AvaloniaFact]
    public async Task Closing_still_closes_the_access_when_the_box_stays_open()
    {
        Harness.UseCulture("en");
        var (adb, _) = Harness.NewBox();

        // The port keeps answering: the window still ends (the user is told to switch debugging off on the TV).
        var window = Harness.OpenMain(adb, Harness.TempData(), new Fakes.FakeOpenProbe());
        await Harness.ConnectAsync(window);
        var closed = false;
        window.Closed += (_, _) => closed = true;
        adb.Calls.Clear();

        window.Close();
        await Harness.WaitUntil(() => closed, 30000);
        Assert.Contains($"disconnect {Serial}", adb.Calls);
    }

    [AvaloniaFact]
    public async Task The_language_button_is_disabled_while_a_session_is_open()
    {
        Harness.UseCulture("en");
        var (adb, _) = Harness.NewBox();
        var window = Harness.OpenMain(adb, Harness.TempData());
        Assert.True(window.LanguageButton.IsEnabled);

        await Harness.ConnectAsync(window);
        Assert.True(window.HasSession);
        Assert.False(window.LanguageButton.IsEnabled);
        Assert.Equal(Strings.LanguageBusyTip, ToolTip.GetTip(window.LanguageButton));

        // Clicking anyway (keyboard, automation) opens nothing.
        window.LanguageButton.RaiseEvent(new Avalonia.Interactivity.RoutedEventArgs(Button.ClickEvent));
        Harness.Settle();
        Assert.DoesNotContain(window.OwnedWindows, owned => owned is LanguageWindow);

        // Access closed from the last step: the button comes back.
        await Harness.ReachPlayerAsync(window);
        ((RadioButton)window.PlayerChoices.Children[^1]).IsChecked = true;
        Harness.Settle();
        Harness.Click(window.NextButton);
        await Harness.WaitUntil(() => window.CurrentPage == 4);
        Harness.Click(window.FinishButton);
        await Harness.WaitUntil(() => !window.HasSession && !window.IsBusy);
        Assert.True(window.LanguageButton.IsEnabled);
        Assert.Equal(Strings.LanguageTip, ToolTip.GetTip(window.LanguageButton));
        window.Close();
        await Harness.WaitUntil(() => !window.IsVisible);
    }

    [AvaloniaTheory]
    [InlineData("fr")]
    [InlineData("ar")]
    public void The_preview_window_puts_the_focus_on_Close(string code)
    {
        Harness.UseCulture(code);
        var window = new PreviewWindow("NovaUI", [AppAssets.Load("previews/novaui-1.png")!, AppAssets.Load("previews/novaui-2.png")!]);
        window.Show();
        Harness.Settle();
        Assert.Same(window.CloseButton, window.FocusManager?.GetFocusedElement());
        window.Close();
    }

    [AvaloniaFact]
    public void The_preview_arrows_follow_the_reading_direction()
    {
        Harness.UseCulture("ar");
        var window = new PreviewWindow("NovaUI", [AppAssets.Load("previews/novaui-1.png")!, AppAssets.Load("previews/novaui-2.png")!]);
        window.Show();
        Harness.Settle();
        Assert.Contains("1 /", window.CounterText.Text, StringComparison.Ordinal);

        // Right to left, the Previous button is on the right: Left goes forward.
        window.KeyPressQwerty(PhysicalKey.ArrowLeft, RawInputModifiers.None);
        Harness.Settle();
        Assert.Contains("2 /", window.CounterText.Text, StringComparison.Ordinal);
        window.Close();
    }
}
