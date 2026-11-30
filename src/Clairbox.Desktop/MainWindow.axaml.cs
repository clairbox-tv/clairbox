using System.ComponentModel;
using System.Globalization;
using Avalonia;
using Avalonia.Automation;
using Avalonia.Controls;
using Avalonia.Controls.Primitives;
using Avalonia.Input;
using Avalonia.Interactivity;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.Media.Imaging;
using Avalonia.Platform.Storage;
using Avalonia.Styling;
using Avalonia.Threading;
using Clairbox.Core.Adb;
using Clairbox.Core.Apks;
using Clairbox.Core.Catalog;
using Clairbox.Core.Devices;
using Clairbox.Core.Localization;
using Clairbox.Core.Discovery;
using Clairbox.Core.Processes;
using Clairbox.Core.Platform;
using Clairbox.Core.Recipes;
using Clairbox.Core.Security;
using Clairbox.Core.Settings;
using Clairbox.Core.Setup;
using Clairbox.Core.Tools;
using Clairbox.Desktop.Resources;

namespace Clairbox.Desktop;

/// <summary>
/// The 5-step wizard: find the box, allow this computer, choose a pack, choose a player, then check and run. Network
/// access is always closed at the end, and before the window closes.
/// </summary>
public partial class MainWindow : Window
{
    private const int PageCount = 5;
    private static readonly HttpClient Http = new() { Timeout = TimeSpan.FromMinutes(5) };
    private static readonly string DefaultDataDirectory = AppPaths.DataDirectory;

    private readonly ProcessRunner _runner = new();
    private readonly string _dataDirectory;
    private readonly IPortProbe _probe;
    private readonly PlatformToolsInstaller _installer;
    private readonly FileJournalStore _journal;
    private readonly HttpApkSource _apks;
    private readonly List<string> _results = [];
    private int _disableLine = -1;
    private int _unavailable;
    private int _dnsColumns = 1;
    private int _disabledApplied;
    private int _disabledKept;

    private IAdbClient? _adb;
    private LoadedCatalog? _catalog;
    private RecipeEngine? _engine;
    private DiscoveredBox? _selectedBox;
    private Session? _session;
    private SetupPlan? _plan;
    private int _nextStep;
    private CatalogApp? _waitingApp;
    private string? _waitingRecipe;
    private int _page;
    private bool _busy;
    private bool _closingDone;
    private SetupSelection? _openedProfile;
    private RadioButton? _dnsCustomCard;
    private TextBox? _dnsHostBox;
    private TextBlock? _dnsHostError;
    private readonly List<StepView> _steps = [];

    public MainWindow()
        : this(null, null, null)
    {
    }

    /// <summary>
    /// For the tests: a stand-in for adb, for the port probe and for the data folder, so that nothing real is touched.
    /// Without an adb stand-in the window behaves exactly as the public constructor.
    /// </summary>
    internal MainWindow(IAdbClient? adb, IPortProbe? probe, string? dataDirectory)
    {
        _dataDirectory = dataDirectory ?? DefaultDataDirectory;
        _probe = probe ?? new TcpPortProbe();
        _installer = new PlatformToolsInstaller(Http, Path.Combine(_dataDirectory, "platform-tools"));
        _journal = new FileJournalStore(Path.Combine(_dataDirectory, "journal"));
        _apks = new HttpApkSource(Http, Path.Combine(_dataDirectory, "apk-cache"));
        InitializeComponent();
        FlowDirection = AppLanguages.IsRightToLeft(CultureInfo.CurrentUICulture) ? FlowDirection.RightToLeft : FlowDirection.LeftToRight;
        FitToScreen();
        LoadLogo();
        ApplyTexts();
        BuildStepper();
        LoadCatalog();
        if (adb is not null)
        {
            UseAdb(adb, "37.0.3"); // Test windows show a real-looking adb revision (README pictures).
        }
        else if (_installer.FindInstalled() is { } installed)
        {
            UseTools(installed);
        }

        ShowPage(0);
    }

    private sealed record Session(string Serial, AdbEndpoint Endpoint, DeviceProfile Profile, string DeviceId);

    /// <summary>One entry of the left-hand stepper: the button, its round mark and its label.</summary>
    private sealed record StepView(Button Button, Border Dot, TextBlock Number, TextBlock Label, string Title);

    private CatalogDocument? Catalog => _catalog?.Document;

    // ---------------------------------------------------------------- texts and pages

    private void ApplyTexts()
    {
        Title = Strings.WindowTitle;
        TitleText.Text = Strings.WindowTitle;
        TaglineText.Text = Strings.Tagline;
        PreviewBannerText.Text = Strings.PreviewBanner;
        AboutText.Text = Strings.About;
        BackButton.Content = Strings.Back;
        NextButton.Content = Strings.Next;
        LanguageButton.Content = Format(Strings.LanguageButton, AppLanguages.Get(CurrentLanguageCode).NativeName);
        AutomationProperties.SetName(LanguageButton, LanguageButton.Content.ToString());

        ToolsTitleText.Text = Strings.ToolsTitle;
        ToolsNoticeText.Text = Strings.ToolsNotice;
        PrepareButton.Content = Strings.ToolsPrepare;
        FindTitleText.Text = Strings.FindTitle;
        FindHelpText.Text = Strings.FindHelp;
        GuideTitleText.Text = Strings.GuideTitle;
        GuidePickText.Text = Strings.GuidePick;
        BuildGuideChoices();
        ScanButton.Content = Strings.FindScan;
        ManualAddressLabel.Text = Strings.ManualAddress;

        AllowTitleText.Text = Strings.AllowTitle;
        AllowHelpText.Text = Strings.AllowHelp;
        PairingCodeLabel.Text = Strings.PairingCode;
        ConnectButton.Content = Strings.Connect;
        DeviceTitleText.Text = Strings.DeviceTitle;
        DeviceText.Text = Strings.DevicePending;
        SuspicionTitleText.Text = Strings.SuspicionTitle;

        PackHelpText.Text = Strings.PackHelp;
        PackTitleText.Text = Strings.PackTitle;
        ProfileTitleText.Text = Strings.ProfileTitle;
        ToolTip.SetTip(OpenProfileButton, Strings.ProfileHelp);
        ToolTip.SetTip(ProfileTitleText, Strings.ProfileHelp);
        AutomationProperties.SetHelpText(OpenProfileButton, Strings.ProfileHelp);
        OpenProfileButton.Content = Strings.ProfileOpen;
        SaveProfileButton.Content = Strings.ProfileSave;
        HelperTitleText.Text = Strings.HelperTitle;
        HelperHelpText.Text = Strings.HelperHelp;
        HomeTitleText.Text = Strings.HomeTitle;
        DnsTitleText.Text = Strings.DnsTitle;
        DnsNoteText.Text = Strings.DnsNotOnBox;
        PlayerHelpText.Text = Strings.PlayerHelp;

        SummaryTitleText.Text = Strings.SummaryTitle;
        RunButton.Content = Strings.Run;
        ConfirmInstallButton.Content = Strings.ConfirmInstall;
        SkipInstallButton.Content = Strings.SkipInstall;
        FinishTitleText.Text = Strings.FinishTitle;
        FinishHelpText.Text = Strings.FinishHelp;
        TurnOffDebuggingBox.Content = Strings.TurnOffDebugging;
        FinishButton.Content = Strings.Finish;
    }

    private void ShowPage(int page)
    {
        _page = page;
        Control[] pages = [FindPage, AllowPage, PackPage, PlayerPage, RunPage];
        string[] titles = [Strings.PageFind, Strings.PageAllow, Strings.PagePack, Strings.PagePlayer, Strings.PageRun];
        for (var i = 0; i < pages.Length; i++)
        {
            pages[i].IsVisible = i == page;
        }

        StepIndicatorText.Text = Format(Strings.StepIndicator, page + 1);
        PageTitleText.Text = titles[page];
        PageScroll.ScrollToHome();
        if (page == 1)
        {
            // The box Connect will really use: the one already connected, the pairing box, or the typed address.
            var address = (AddressBox.Text ?? string.Empty).Trim();
            var target = _session is not null ? $"{_session.Profile.DisplayName} ({_session.Endpoint})"
                : _selectedBox is not null && (_selectedBox.Source == DiscoverySource.PairingRequested || _selectedBox.Endpoint.ToString() == address)
                    ? Describe(_selectedBox)
                    : address;
            AllowTargetText.Text = Format(Strings.AllowTarget, target);
        }

        if (page == 4)
        {
            PrepareRunPage();
        }

        UpdateNavigation();

        // Put the keyboard on the page's main action, so that Enter or Space does the next obvious thing.
        if (page == 1 && _session is null && PairingPanel.IsVisible)
        {
            PairingCodeBox.Focus();
        }
        else if (page == 1 && _session is null && ConnectButton.IsEnabled)
        {
            ConnectButton.Focus();
        }

        // Never on Run: Enter pressed again after Next would start the changes on the box.
    }

    private void UpdateNavigation()
    {
        var running = _busy || _waitingApp is not null;
        BackButton.IsEnabled = _page > 0 && !running && _nextStep == 0;
        NextButton.IsVisible = _page < PageCount - 1;
        NextButton.IsEnabled = !_busy && _page switch
        {
            0 => _adb is not null && (_selectedBox is not null || AdbEndpoint.TryParse(AddressBox.Text, out _)),
            1 => _session is not null,
            2 => SelectedRecipeIds() is not null && !CustomDnsIncomplete,
            3 => PlayerChoices.Children.OfType<RadioButton>().Any(choice => choice.IsChecked == true),
            _ => false,
        };

        // Says what is still missing, so a greyed-out Next is never a mystery.
        NextHintText.Text = !NextButton.IsVisible || NextButton.IsEnabled || _busy
            ? string.Empty
            : _page switch
            {
                0 => _adb is null ? Strings.HintTools : Strings.HintFind,
                1 => Strings.HintAllow,
                2 => SelectedRecipeIds() is null ? Strings.HintPack : Strings.HintDnsCustom,
                _ => Strings.HintPlayer,
            };
        RefreshStepper();
        UpdateLanguageButton();
    }

    private static string CurrentLanguageCode => AppLanguages.CodeFor(CultureInfo.CurrentUICulture) ?? AppLanguages.English;

    /// <summary>The language can only change while nothing runs and no box is open: the change restarts the window.</summary>
    private bool CanChangeLanguage =>
        !_busy && _waitingApp is null && _session is null
        && !ToolsProgress.IsVisible && !ScanProgress.IsVisible;

    private void UpdateLanguageButton()
    {
        LanguageButton.IsEnabled = CanChangeLanguage;
        ToolTip.SetTip(LanguageButton, CanChangeLanguage ? Strings.LanguageTip : Strings.LanguageBusyTip);
    }

    /// <summary>
    /// Saves the choice and starts a fresh copy of the app. Only when nothing runs and no session is open, so closing
    /// this window has no network access to close (rule 3); OnClosing still closes any session if one slipped in.
    /// </summary>
    private async void OnLanguageClick(object? sender, RoutedEventArgs e)
    {
        if (!CanChangeLanguage)
        {
            UpdateLanguageButton();
            return;
        }

        // Read before the picker opens: the picker previews each language by changing the UI culture.
        var current = CurrentLanguageCode;
        var picker = new LanguageWindow(current);
        if (!await picker.ShowPickerAsync(this) || string.Equals(picker.SelectedCode, current, StringComparison.Ordinal))
        {
            return;
        }

        if (!CanChangeLanguage)
        {
            return;
        }

        // The choice is saved first: if the new copy cannot be started (for example under "dotnet run" with an
        // unknown entry point), the user opens the app again by hand and finds it in the chosen language.
        if (!new SettingsStore(App.SettingsPath).SaveLanguage(picker.SelectedCode) || !AppRestarter.TryStartNewInstance())
        {
            await ShowMessageAsync(Strings.LanguageRestartFailed);
            return;
        }

        Close();
    }

    private Task ShowMessageAsync(string text) => MessageDialog.ShowAsync(this, text);

    // ---------------------------------------------------------------- window, logo and stepper

    /// <summary>Keeps the whole window on screen on small laptops (for example 1280 x 720 usable at 150 %).</summary>
    private void FitToScreen()
    {
        var width = Tokens.Get<double>("MainWindowWidth");
        var height = Tokens.Get<double>("MainWindowHeight");
        var minWidth = Tokens.Get<double>("MainWindowMinWidth");
        var minHeight = Tokens.Get<double>("MainWindowMinHeight");
        if (Screens.Primary is { } screen)
        {
            var areaWidth = screen.WorkingArea.Width / screen.Scaling;
            var areaHeight = screen.WorkingArea.Height / screen.Scaling;
            minWidth = Math.Min(minWidth, areaWidth);
            minHeight = Math.Min(minHeight, areaHeight);
            width = Math.Min(width, areaWidth);
            height = Math.Min(height, areaHeight);
        }

        MinWidth = minWidth;
        MinHeight = minHeight;
        Width = width;
        Height = height;
    }

    /// <summary>Shows the logo when the image is part of the build; otherwise the name stands alone.</summary>
    private void LoadLogo()
    {
        if (AppAssets.Load("clairbox-logo.png") is { } logo)
        {
            LogoImage.Source = logo;
            LogoImage.IsVisible = true;
        }
    }

    private void BuildStepper()
    {
        string[] titles = [Strings.PageFind, Strings.PageAllow, Strings.PagePack, Strings.PagePlayer, Strings.PageRun];
        var size = Tokens.Get<double>("StepDotSize");
        for (var i = 0; i < titles.Length; i++)
        {
            var index = i;
            var number = new TextBlock
            {
                Text = (i + 1).ToString(CultureInfo.CurrentCulture),
                FontWeight = FontWeight.SemiBold,
                HorizontalAlignment = HorizontalAlignment.Center,
                VerticalAlignment = VerticalAlignment.Center,
            };
            var dot = new Border
            {
                Width = size,
                Height = size,
                CornerRadius = new CornerRadius(size / 2),
                BorderThickness = Tokens.Get<Thickness>("StepDotBorder"),
                Margin = Tokens.Get<Thickness>("InlineGap"),
                Child = number,
            };
            var label = new TextBlock { Text = titles[i], VerticalAlignment = VerticalAlignment.Center };
            var row = new Grid();
            row.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
            row.ColumnDefinitions.Add(new ColumnDefinition());
            Grid.SetColumn(label, 1);
            row.Children.Add(dot);
            row.Children.Add(label);
            var button = new Button { Theme = Tokens.Get<ControlTheme>("StepItem"), Content = row };
            button.Click += (_, _) => GoBackTo(index);
            StepperPanel.Children.Add(button);
            _steps.Add(new StepView(button, dot, number, label, titles[i]));
        }
    }

    /// <summary>Done steps are green with a tick, the current one is blue, the next ones are outlined.</summary>
    private void RefreshStepper()
    {
        for (var i = 0; i < _steps.Count; i++)
        {
            var step = _steps[i];
            var done = i < _page;
            var current = i == _page;
            step.Number.Text = done ? "✓" : (i + 1).ToString(CultureInfo.CurrentCulture);
            step.Dot.Background = BrushFor(done ? "SuccessBrush" : current ? "AccentBrush" : "TransparentBrush");
            step.Dot.BorderBrush = BrushFor(done ? "SuccessBrush" : current ? "AccentBrush" : "HoverBorderBrush");
            step.Number.Foreground = BrushFor(done || current ? "BackgroundBrush" : "MutedTextBrush");
            step.Label.Foreground = BrushFor(done || current ? "TextBrush" : "MutedTextBrush");
            step.Label.FontWeight = current ? FontWeight.SemiBold : FontWeight.Normal;
            step.Button.Background = BrushFor(current ? "SelectedSurfaceBrush" : "TransparentBrush");

            // Going back through the stepper follows the same rule as the Back button.
            step.Button.IsEnabled = done && BackButton.IsEnabled && CanReturnTo(i);
            var state = done ? Strings.StepDone : current ? Strings.StepCurrent : Strings.StepUpcoming;
            AutomationProperties.SetName(
                step.Button, Format(Strings.StepAccessibleName, Format(Strings.StepIndicator, i + 1), step.Title, state));
        }
    }

    private void GoBackTo(int page)
    {
        if (page < _page && BackButton.IsEnabled && CanReturnTo(page))
        {
            ShowPage(page);
        }
    }

    /// <summary>Without an open session (access closed), the choice pages make no sense: only steps 1 and 2 stay open.</summary>
    private bool CanReturnTo(int page) => page <= 1 || _session is not null;

    /// <summary>Two columns for the home screen choices when there is room, one otherwise.</summary>
    private void OnPackPageSizeChanged(object? sender, SizeChangedEventArgs e)
    {
        var width = e.NewSize.Width;
        var wide = width >= Tokens.Get<double>("PackWideWidth");
        var columns = PackPage.ColumnDefinitions;

        // Wide: the packs take two parts, the home screen and DNS three, so that the three homes sit on one line.
        columns[0].Width = new GridLength(wide ? 2 : 1, GridUnitType.Star);
        columns[2].Width = new GridLength(wide ? 3 : 1, GridUnitType.Star);
        HomeChoices.Columns = wide ? 3 : width >= Tokens.Get<double>("PackTwoColumnsWidth") ? 2 : 1;
        _dnsColumns = wide ? 2 : 1;
        ArrangeDnsChoices();
    }

    /// <summary>Puts the DNS cards in a grid: <see cref="_dnsColumns"/> per row, the custom card always across the full width.</summary>
    private void ArrangeDnsChoices()
    {
        DnsChoices.RowDefinitions.Clear();
        var row = 0;
        var column = 0;
        foreach (var card in DnsChoices.Children.OfType<RadioButton>())
        {
            var full = _dnsColumns == 1 || ReferenceEquals(card, _dnsCustomCard);
            if (full && column != 0)
            {
                row++;
                column = 0;
            }

            Grid.SetRow(card, row);
            Grid.SetColumn(card, full ? 0 : column);
            Grid.SetColumnSpan(card, full ? 2 : 1);
            if (full || column == 1)
            {
                row++;
                column = 0;
            }
            else
            {
                column = 1;
            }
        }

        if (column == 1)
        {
            row++;
        }

        for (var i = 0; i < row; i++)
        {
            DnsChoices.RowDefinitions.Add(new RowDefinition(GridLength.Auto));
        }
    }

    private void OnBackClick(object? sender, RoutedEventArgs e)
    {
        if (_page > 0 && BackButton.IsEnabled)
        {
            // After access was closed, Back goes to "Allow this computer" to connect again.
            ShowPage(CanReturnTo(_page - 1) ? _page - 1 : 1);
        }
    }

    private async void OnNextClick(object? sender, RoutedEventArgs e)
    {
        if (!NextButton.IsEnabled)
        {
            return;
        }

        // Another box than the connected one: close access to the connected box first, never keep two sessions.
        if (_page == 0 && _session is not null && !TargetIsSessionBox())
        {
            if (!await CloseSessionForOtherBoxAsync())
            {
                return;
            }
        }

        if (_page < PageCount - 1)
        {
            ShowPage(_page + 1);
        }
    }

    /// <summary>Whether the box chosen on step 1 is the one of the open session.</summary>
    private bool TargetIsSessionBox()
    {
        if (_session is null)
        {
            return true;
        }

        if (_selectedBox?.Source == DiscoverySource.PairingRequested)
        {
            return _selectedBox.Endpoint.Address.Equals(_session.Endpoint.Address);
        }

        // An address that does not parse cannot be connected to: the open session stays the target.
        return !AdbEndpoint.TryParse(AddressBox.Text, out var endpoint) || endpoint is null || endpoint == _session.Endpoint;
    }

    /// <summary>Closes access to the connected box with the usual closing steps, then shows step 2 as not connected.</summary>
    private async Task<bool> CloseSessionForOtherBoxAsync()
    {
        SetStatus(FindStatusText, Strings.SwitchClosing, "TextBrush");
        if (!await CloseAccessAsync())
        {
            SetStatus(FindStatusText, FinishStatusText.Text ?? string.Empty, "DangerBrush");
            return false;
        }

        FindStatusText.Text = string.Empty;
        FinishStatusText.Text = string.Empty;
        DeviceText.Text = Strings.DevicePending;
        SuspicionPanel.IsVisible = false;
        BuildPlayerChoices();
        RefreshModelListText();
        SetStatus(ConnectStatusText, Strings.SwitchClosed, "MutedTextBrush");
        return true;
    }

    // ---------------------------------------------------------------- catalog

    private void LoadCatalog()
    {
        try
        {
            _catalog = EmbeddedCatalog.Load(_dataDirectory);
        }
        catch (CatalogException ex)
        {
            PreviewBannerText.Text = Format(Strings.CatalogRefused, ex.Error);
            PreviewBanner.IsVisible = true;
            return;
        }

        PreviewBanner.IsVisible = !(_catalog.IsSigned);
        BuildPackChoices(_catalog.Document);
    }

    // ---------------------------------------------------------------- 1. find

    /// <summary>One choice per kind of box; each shows the path to turn on debugging, with the menu names as on the TV.</summary>
    private void BuildGuideChoices()
    {
        (string Label, string Steps)[] kinds =
        [
            (Strings.GuideKindFireTv, Strings.GuideFireTv),
            (Strings.GuideKindGoogleTv, Strings.GuideGoogleTv),
            (Strings.GuideKindAndroidTv12, Strings.GuideAndroidTv12),
            (Strings.GuideKindAndroidTv9, Strings.GuideAndroidTv9),
        ];
        GuideChoices.Children.Clear();
        foreach (var (label, steps) in kinds)
        {
            var choice = new RadioButton
            {
                Theme = Tokens.Get<ControlTheme>("Chip"),
                GroupName = "GuideKind",
                Content = new TextBlock { Text = label, FontWeight = FontWeight.SemiBold },
            };
            choice.IsCheckedChanged += (_, _) =>
            {
                if (choice.IsChecked == true)
                {
                    GuideStepsText.Text = steps;
                }
            };
            GuideChoices.Children.Add(choice);
        }
    }

    private void UseTools(InstalledPlatformTools tools) =>
        UseAdb(new AdbClient(tools.AdbPath, _runner), tools.Revision);

    private void UseAdb(IAdbClient adb, string revision)
    {
        _adb = adb;
        ToolsStatusText.Text = Format(Strings.ToolsReady, revision);
        ToolsStatusText.Foreground = BrushFor("TextBrush");
        PrepareButton.IsVisible = false;

        // Nothing left to do here: one line with a green dot, the explanation stays in the tooltip.
        ToolsTitleText.IsVisible = false;
        ToolsNoticeText.IsVisible = false;
        ToolsReadyDot.IsVisible = true;
        ToolsStatusRow.Margin = Tokens.Get<Thickness>("ZeroMargin");
        ToolTip.SetTip(ToolsStatusRow, Strings.ToolsNotice);
        ToolsCard.Padding = Tokens.Get<Thickness>("ChoicePadding");
        FindPanel.IsEnabled = true;
        UpdateNavigation();
    }

    private async void OnPrepareClick(object? sender, RoutedEventArgs e)
    {
        PrepareButton.IsEnabled = false;
        ToolsProgress.IsVisible = true;
        UpdateLanguageButton();
        ToolsStatusText.Text = Strings.ToolsDownloading;
        try
        {
            var tools = await _installer.InstallAsync(new Progress<double>(v => ToolsProgress.Value = v));
            UseTools(tools);
        }
        catch (Exception ex) when (ex is PlatformToolsException or HttpRequestException or IOException or TaskCanceledException)
        {
            ToolsStatusText.Text = Format(Strings.ToolsError, ex is PlatformToolsException p ? p.Error.ToString() : ex.GetType().Name);
            ToolsStatusText.Foreground = BrushFor("DangerBrush");
            PrepareButton.IsEnabled = true;
        }
        finally
        {
            ToolsProgress.IsVisible = false;
            UpdateLanguageButton();
        }
    }

    private async void OnScanClick(object? sender, RoutedEventArgs e)
    {
        if (_adb is null)
        {
            return;
        }

        ScanButton.IsEnabled = false;
        ScanProgress.IsVisible = true;
        UpdateLanguageButton();
        FindStatusText.Text = Strings.FindScanning;
        BoxList.Items.Clear();
        try
        {
            await _adb.StartServerAsync();
            var boxes = await new BoxDiscovery(_adb, _probe).DiscoverAsync(new Progress<double>(v => ScanProgress.Value = v));
            foreach (var box in boxes)
            {
                BoxList.Items.Add(new ListBoxItem { Content = Describe(box), Tag = box });
            }

            FindStatusText.Text = boxes.Count == 0 ? Strings.FindNone : Format(Strings.FindFoundCount, boxes.Count);
            if (boxes.Count == 1)
            {
                BoxList.SelectedIndex = 0;
            }
        }
        finally
        {
            ScanProgress.IsVisible = false;
            ScanButton.IsEnabled = true;
            UpdateLanguageButton();
        }
    }

    private void OnBoxSelected(object? sender, SelectionChangedEventArgs e)
    {
        _selectedBox = (BoxList.SelectedItem as ListBoxItem)?.Tag as DiscoveredBox;
        if (_selectedBox is not null)
        {
            AddressBox.Text = _selectedBox.Source == DiscoverySource.PairingRequested ? string.Empty : _selectedBox.Endpoint.ToString();
        }

        PairingPanel.IsVisible = _selectedBox?.Source == DiscoverySource.PairingRequested;
        UpdateNavigation();
    }

    private void OnAddressChanged(object? sender, TextChangedEventArgs e) => UpdateNavigation();

    /// <summary>Enter in the address field, or a double click on a box, moves on like Next.</summary>
    private void OnAddressKeyDown(object? sender, KeyEventArgs e)
    {
        if (e.Key == Key.Enter && NextButton.IsEnabled)
        {
            e.Handled = true;
            OnNextClick(sender, e);
        }
    }

    private void OnBoxDoubleClick(object? sender, TappedEventArgs e)
    {
        if (BoxList.SelectedItem is not null && NextButton.IsEnabled)
        {
            OnNextClick(sender, e);
        }
    }

    /// <summary>Enter after typing the pairing code connects, like the Connect button.</summary>
    private void OnPairingKeyDown(object? sender, KeyEventArgs e)
    {
        if (e.Key == Key.Enter && ConnectButton.IsEnabled)
        {
            e.Handled = true;
            OnConnectClick(sender, e);
        }
    }

    // ---------------------------------------------------------------- 2. allow

    private async void OnConnectClick(object? sender, RoutedEventArgs e)
    {
        if (_adb is null)
        {
            return;
        }

        _busy = true;
        ConnectButton.IsEnabled = false;
        UpdateNavigation();
        SetStatus(ConnectStatusText, Strings.Connecting, "TextBrush");
        try
        {
            var endpoint = await ResolveEndpointAsync();
            if (endpoint is null)
            {
                return;
            }

            // Was network ADB open before we touched the box? (weak sign of a tampered box)
            var wasOpen = _selectedBox?.Source == DiscoverySource.PortScan && endpoint.Port == AdbEndpoint.ClassicPort;
            var outcome = await _adb.ConnectAsync(endpoint);
            if (!outcome.Succeeded)
            {
                SetStatus(ConnectStatusText, Format(Strings.ConnectFailed, outcome.Output), "DangerBrush");
                return;
            }

            var serial = endpoint.ToString();
            var state = (await _adb.ListDevicesAsync()).FirstOrDefault(d => d.Serial == serial)?.State;
            if (state == AdbDeviceState.Unauthorized)
            {
                SetStatus(ConnectStatusText, Strings.Unauthorized, "DangerBrush");
                return;
            }

            var profile = await new DeviceProfiler(_adb).ReadAsync(serial, wasOpen);
            var deviceId = await DeviceIdentity.ResolveAsync(_adb, serial);
            _session = new Session(serial, endpoint, profile, deviceId);
            _engine = new RecipeEngine(_adb, _journal, _apks);
            ShowProfile(profile);
            BuildPlayerChoices();
            RefreshForBox(profile);
            SetStatus(ConnectStatusText, Strings.Connected, "SuccessBrush");
            FinishPanel.IsEnabled = true;
            FinishStatusText.Text = string.Empty;
        }
        finally
        {
            _busy = false;
            ConnectButton.IsEnabled = true;
            UpdateNavigation();
            if (_session is not null && _page == 1 && NextButton.IsEnabled)
            {
                NextButton.Focus();
            }
        }
    }

    /// <summary>Returns the endpoint to connect to, pairing first when the TV asked for a code.</summary>
    private async Task<AdbEndpoint?> ResolveEndpointAsync()
    {
        if (_selectedBox?.Source == DiscoverySource.PairingRequested)
        {
            var code = (PairingCodeBox.Text ?? string.Empty).Trim();
            if (code.Length != 6 || !code.All(char.IsAsciiDigit))
            {
                SetStatus(ConnectStatusText, Strings.InvalidCode, "DangerBrush");
                return null;
            }

            var paired = await _adb!.PairAsync(_selectedBox.Endpoint, code);
            if (!paired.Succeeded)
            {
                SetStatus(ConnectStatusText, Format(Strings.ConnectFailed, paired.Output), "DangerBrush");
                return null;
            }

            // After pairing, the box announces its connect service on the same address.
            var connect = (await _adb.ListMdnsServicesAsync())
                .FirstOrDefault(s => s.IsConnectService && s.Endpoint.Address.Equals(_selectedBox.Endpoint.Address));
            if (connect is not null)
            {
                return connect.Endpoint;
            }
        }

        if (!AdbEndpoint.TryParse(AddressBox.Text, out var endpoint) || endpoint is null)
        {
            SetStatus(ConnectStatusText, Strings.InvalidAddress, "DangerBrush");
            return null;
        }

        return endpoint;
    }

    private void ShowProfile(DeviceProfile profile)
    {
        var family = profile.Family switch
        {
            DeviceFamily.GoogleTv => Strings.FamilyGoogleTv,
            DeviceFamily.AndroidTv => Strings.FamilyAndroidTv,
            DeviceFamily.FireOs => Strings.FamilyFireOs,
            _ => Strings.FamilyOther,
        };
        var version = profile.FireOsVersion ?? profile.AndroidVersion;
        var free = profile.FreeStorageBytes is { } bytes
            ? Format(Strings.GigabytesFormat, bytes / 1024d / 1024 / 1024)
            : Strings.Unknown;
        DeviceText.Text = Format(Strings.DeviceSummary, profile.DisplayName, family, version, free);

        var lines = profile.Suspicions.Select(signal => signal switch
        {
            SuspicionSignal.TestKeys => Strings.SuspicionTestKeys,
            SuspicionSignal.AdbWithoutAuthorization => Strings.SuspicionAdbSecure,
            SuspicionSignal.NoPlayStore => Strings.SuspicionNoPlayStore,
            _ => Strings.SuspicionAdbOpen,
        }).Select(line => "• " + line);
        SuspicionListText.Text = string.Join(Environment.NewLine, lines);
        SuspicionPanel.IsVisible = profile.Suspicions.Count > 0;
        DeviceCard.IsVisible = true;
    }

    // ---------------------------------------------------------------- 3. pack

    private void BuildPackChoices(CatalogDocument catalog)
    {
        foreach (var pack in catalog.AllPacks)
        {
            PackChoices.Children.Add(Choice("pack", pack, Localize(pack.Title), Localize(pack.Description), OnPackChecked));
        }

        PackChoices.Children.Add(Choice("pack", null, Strings.PackCustom, Strings.PackCustomDescription, OnPackChecked));

        var keepHome = Choice("home", null, Strings.HomeKeep, Strings.HomeKeepDescription, OnOptionChecked);
        keepHome.IsChecked = true;
        keepHome.Margin = Tokens.Get<Thickness>("GridCellMargin");
        HomeChoices.Children.Add(keepHome);
        foreach (var home in catalog.HomeRecipes)
        {
            var choice = Choice("home", home, Localize(home.Title), Localize(home.Description), OnOptionChecked, HomeCardContent(catalog, home));
            choice.Margin = Tokens.Get<Thickness>("GridCellMargin");
            HomeChoices.Children.Add(choice);
        }

        // Optional and off by default: the box keeps its DNS unless the user picks one.
        var noDns = Choice("dns", null, Strings.DnsNone, Strings.DnsNoneDescription, OnDnsChecked, oneLine: true);
        noDns.IsChecked = true;
        noDns.Margin = Tokens.Get<Thickness>("GridCellMargin");
        DnsChoices.Children.Add(noDns);
        foreach (var dns in catalog.DnsRecipes)
        {
            var choice = Choice("dns", dns, Localize(dns.Title), Localize(dns.Description), OnDnsChecked, oneLine: true);
            choice.Margin = Tokens.Get<Thickness>("GridCellMargin");
            DnsChoices.Children.Add(choice);
        }

        var custom = BuildCustomDnsCard();
        custom.Margin = Tokens.Get<Thickness>("GridCellMargin");
        DnsChoices.Children.Add(custom);
        ArrangeDnsChoices();

        foreach (var recipe in catalog.PlainRecipes)
        {
            var box = new CheckBox { Content = $"{Localize(recipe.Title)}  ·  {Localize(recipe.Description)}", Tag = recipe };
            box.IsCheckedChanged += (_, _) => UpdateNavigation();
            CustomPanel.Children.Add(box);
        }
    }

    private void OnPackChecked(object? sender, RoutedEventArgs e)
    {
        CustomPanel.IsVisible = (sender as RadioButton)?.Tag is null;
        RefreshModelListText();
        UpdateNavigation();
    }

    private void OnOptionChecked(object? sender, RoutedEventArgs e) => UpdateNavigation();

    // ---------------------------------------------------------------- custom private DNS

    /// <summary>The "Custom DNS" card: a host name field that is only active while this card is chosen.</summary>
    private RadioButton BuildCustomDnsCard()
    {
        var panel = new StackPanel();
        panel.Children.Add(new TextBlock { Text = Strings.DnsCustom, Classes = { "choiceTitle" } });
        panel.Children.Add(WithTip(
            new TextBlock
            {
                Text = Strings.DnsCustomDescription,
                Classes = { "small" },
                TextWrapping = TextWrapping.NoWrap,
                TextTrimming = TextTrimming.WordEllipsis,
                Margin = Tokens.Get<Thickness>("TextGapTop"),
            },
            Strings.DnsCustomDescription));
        _dnsHostBox = new TextBox
        {
            MaxLength = 300,
            IsEnabled = false,
            FlowDirection = FlowDirection.LeftToRight,
            Margin = Tokens.Get<Thickness>("StackGap"),
        };
        AutomationProperties.SetName(_dnsHostBox, Strings.DnsCustomLabel);
        _dnsHostBox.TextChanged += (_, _) => RefreshCustomDns();
        panel.Children.Add(_dnsHostBox);
        _dnsHostError = new TextBlock
        {
            Classes = { "small" },
            Foreground = BrushFor("WarningBrush"),
            Margin = Tokens.Get<Thickness>("TextGapTop"),
            IsVisible = false,
        };
        panel.Children.Add(_dnsHostError);
        panel.Children.Add(WithTip(
            new TextBlock
            {
                Text = Strings.DnsCustomTrust,
                Classes = { "small" },
                TextWrapping = TextWrapping.NoWrap,
                TextTrimming = TextTrimming.WordEllipsis,
                Margin = Tokens.Get<Thickness>("TextGapTop"),
            },
            Strings.DnsCustomTrust));

        // Same rules as the catalog's DNS choices (greyed out where private DNS is not offered); the steps come from Core.
        var title = new LocalizedText(Strings.DnsCustom, Strings.DnsCustom);
        var tag = new CatalogRecipe(CustomPrivateDns.RecipeId, title, title, []);
        _dnsCustomCard = Choice("dns", tag, Strings.DnsCustom, Strings.DnsCustomDescription, OnDnsChecked, panel);

        // Choosing another DNS option unchecks this card after that option's own event: refresh when it is unchecked too,
        // otherwise a name left invalid would keep Next greyed out.
        _dnsCustomCard.IsCheckedChanged += (_, _) => RefreshCustomDns();
        _dnsCustomCard.PropertyChanged += (_, change) =>
        {
            if (change.Property == IsEnabledProperty)
            {
                RefreshCustomDns();
            }
        };
        return _dnsCustomCard;
    }

    private void OnDnsChecked(object? sender, RoutedEventArgs e)
    {
        RefreshCustomDns();
        if (ReferenceEquals(sender, _dnsCustomCard) && _dnsHostBox is { IsEnabled: true } box)
        {
            Dispatcher.UIThread.Post(() => box.Focus());
        }
    }

    private bool CustomDnsChosen => _dnsCustomCard is { IsChecked: true, IsEnabled: true };

    /// <summary>The custom DNS card is chosen but its host name is empty or not valid: Next waits.</summary>
    private bool CustomDnsIncomplete =>
        CustomDnsChosen && !PrivateDnsHost.TryParse(_dnsHostBox?.Text, out _, out _);

    private string? CustomDnsHostText => CustomDnsChosen ? _dnsHostBox?.Text : null;

    /// <summary>Enables the field only with its card, and shows what is wrong with the typed name as the user types.</summary>
    private void RefreshCustomDns()
    {
        if (_dnsHostBox is null || _dnsHostError is null)
        {
            return;
        }

        _dnsHostBox.IsEnabled = CustomDnsChosen;
        var message = string.Empty;
        if (CustomDnsChosen && !PrivateDnsHost.TryParse(_dnsHostBox.Text, out _, out var error) && error != PrivateDnsHostError.Empty)
        {
            message = error switch
            {
                PrivateDnsHostError.IpAddress => Strings.DnsHostIp,
                PrivateDnsHostError.NotJustAName => Strings.DnsHostNotJustName,
                PrivateDnsHostError.BadCharacters => Strings.DnsHostBadCharacters,
                _ => Strings.DnsHostBadShape,
            };
        }

        _dnsHostError.Text = message;
        _dnsHostError.IsVisible = !(message.Length == 0);
        UpdateNavigation();
    }

    private CatalogPack? SelectedPack =>
        PackChoices.Children.OfType<RadioButton>().FirstOrDefault(choice => choice.IsChecked == true)?.Tag as CatalogPack;

    private static T? Chosen<T>(Panel panel)
        where T : class =>
        panel.Children.OfType<RadioButton>().FirstOrDefault(choice => choice.IsChecked == true)?.Tag as T;

    /// <summary>Says which tested list "fewer ads" will use on this box, or that there is none yet.</summary>
    private void RefreshModelListText()
    {
        if (Catalog is null || _session is null || SelectedPack is not { ModelList: true })
        {
            ModelListText.Text = string.Empty;
            return;
        }

        var lists = SetupPlanner.MatchingLists(Catalog, _session.Profile);
        ModelListText.Text = lists.Count == 0
            ? Strings.ModelListMissing
            : Format(Strings.ModelListFound, string.Join(", ", lists.Select(list => Localize(list.Title))), lists[0].Steps.Count);
    }

    /// <summary>After connecting: the DNS options only exist where Android private DNS works.</summary>
    private void RefreshForBox(DeviceProfile profile)
    {
        foreach (var choice in DnsChoices.Children.OfType<RadioButton>().Where(choice => choice.Tag is not null))
        {
            choice.IsEnabled = profile.SupportsPrivateDns;
            if (!profile.SupportsPrivateDns && choice.IsChecked == true)
            {
                DnsChoices.Children.OfType<RadioButton>().First().IsChecked = true;
            }
        }

        DnsNoteText.Text = profile.PrivateDnsMayBeResetByUpdates ? Strings.DnsFireTvNote : Strings.DnsNotOnBox;
        DnsNoteText.IsVisible = !(profile.SupportsPrivateDns && !profile.PrivateDnsMayBeResetByUpdates);
        RefreshCustomDns();
        RefreshModelListText();
    }

    /// <summary>The recipes chosen on the pack page, or null while nothing is chosen.</summary>
    private List<string>? SelectedRecipeIds()
    {
        var chosen = PackChoices.Children.OfType<RadioButton>().FirstOrDefault(choice => choice.IsChecked == true);
        if (chosen is null)
        {
            return null;
        }

        return chosen.Tag is CatalogPack pack
            ? pack.Recipes.ToList()
            : CustomPanel.Children.OfType<CheckBox>()
                .Where(box => box.IsChecked == true)
                .Select(box => ((CatalogRecipe)box.Tag!).Id)
                .ToList();
    }

    // ---------------------------------------------------------------- help profile

    /// <summary>
    /// Opens a profile prepared by someone the user trusts. It only fills in the choices on screen: the user reads
    /// them on every page and nothing runs before "Run".
    /// </summary>
    private async void OnOpenProfileClick(object? sender, RoutedEventArgs e)
    {
        if (Catalog is null)
        {
            return;
        }

        var files = await StorageProvider.OpenFilePickerAsync(new FilePickerOpenOptions
        {
            AllowMultiple = false,
            FileTypeFilter = [ProfileFileType()],
        });
        if (files.Count == 0)
        {
            return;
        }

        try
        {
            await using var stream = await files[0].OpenReadAsync();
            var selection = HelpProfiles.Read(await ReadLimitedAsync(stream, HelpProfiles.MaxBytes), Catalog);
            ApplySelection(selection);
            SetStatus(ProfileStatusText, Strings.ProfileLoaded, "SuccessBrush");
        }
        catch (Exception ex) when (ex is HelpProfileException or IOException or UnauthorizedAccessException)
        {
            var text = ex is HelpProfileException profile
                ? profile.Error switch
                {
                    HelpProfileError.Unknown => Strings.ProfileUnknown,
                    HelpProfileError.Newer => Strings.ProfileNewer,
                    _ => Strings.ProfileInvalid,
                }
                : Strings.ProfileInvalid;
            SetStatus(ProfileStatusText, text, "WarningBrush");
        }
    }

    /// <summary>The "Name (*.ext)|*.ext" filter of the translated texts, as a file type of the system picker.</summary>
    private static FilePickerFileType ProfileFileType()
    {
        var parts = Strings.ProfileFilter.Split('|');
        var patterns = parts.Length > 1
            ? parts[1].Split(';', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries)
            : [$"*{HelpProfiles.Extension}"];
        return new FilePickerFileType(parts[0]) { Patterns = patterns };
    }

    /// <summary>Reads a whole stream, refusing anything larger than a help profile can be.</summary>
    private static async Task<byte[]> ReadLimitedAsync(Stream stream, int maxBytes)
    {
        using var buffer = new MemoryStream();
        var chunk = new byte[4096];
        int read;
        while ((read = await stream.ReadAsync(chunk)) > 0)
        {
            buffer.Write(chunk, 0, read);
            if (buffer.Length > maxBytes)
            {
                throw new HelpProfileException(HelpProfileError.TooLarge);
            }
        }

        return buffer.ToArray();
    }

    private void ApplySelection(SetupSelection selection)
    {
        _openedProfile = selection;
        foreach (var choice in PackChoices.Children.OfType<RadioButton>())
        {
            choice.IsChecked = choice.Tag is CatalogPack pack ? pack.Id == selection.Pack : selection.Pack is null;
        }

        foreach (var box in CustomPanel.Children.OfType<CheckBox>())
        {
            box.IsChecked = selection.Pack is null && (selection.Recipes ?? []).Contains(((CatalogRecipe)box.Tag!).Id);
        }

        SelectRecipe(HomeChoices, selection.Home);
        SelectRecipe(DnsChoices, selection.Dns);
        if (_dnsHostBox is not null)
        {
            _dnsHostBox.Text = selection.DnsHost ?? string.Empty;
        }

        SelectPlayer(selection.Player);
        UpdateNavigation();
    }

    /// <summary>Checks the option with this recipe, or the default one when it is absent or not offered here.</summary>
    private static void SelectRecipe(Panel panel, string? id)
    {
        var choices = panel.Children.OfType<RadioButton>().ToList();
        var target = choices.FirstOrDefault(choice => choice.IsEnabled && choice.Tag is CatalogRecipe recipe && recipe.Id == id)
                     ?? choices.FirstOrDefault(choice => choice.Tag is null);
        if (target is not null)
        {
            target.IsChecked = true;
        }
    }

    private void SelectPlayer(string? id)
    {
        var choices = PlayerChoices.Children.OfType<RadioButton>().ToList();
        var target = choices.FirstOrDefault(choice => choice.IsEnabled && choice.Tag is CatalogApp app && app.Id == id)
                     ?? choices.FirstOrDefault(choice => choice.Tag is null);
        if (target is not null)
        {
            target.IsChecked = true;
        }
    }

    /// <summary>For the helper: saves the choices made in the wizard so that someone else can open them.</summary>
    private async void OnSaveProfileClick(object? sender, RoutedEventArgs e)
    {
        if (CustomDnsIncomplete)
        {
            SetStatus(SaveProfileStatusText, Strings.HintDnsCustom, "WarningBrush");
            return;
        }

        var selection = new SetupSelection(
            SelectedPack?.Id,
            SelectedPack is null ? SelectedRecipeIds() : null,
            Chosen<CatalogRecipe>(HomeChoices)?.Id,
            SelectedPlayerId(),
            Chosen<CatalogRecipe>(DnsChoices)?.Id,
            PrivateDnsHost.Normalize(CustomDnsHostText));
        var file = await StorageProvider.SaveFilePickerAsync(new FilePickerSaveOptions
        {
            FileTypeChoices = [ProfileFileType()],
            DefaultExtension = HelpProfiles.Extension.TrimStart('.'),
            SuggestedFileName = Strings.ProfileFileName + HelpProfiles.Extension,
        });
        if (file is null)
        {
            return;
        }

        try
        {
            await using var stream = await file.OpenWriteAsync();
            stream.SetLength(0);
            await stream.WriteAsync(HelpProfiles.Write(selection, DateTimeOffset.UtcNow));
            SetStatus(SaveProfileStatusText, Strings.ProfileSaved, "SuccessBrush");
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
            SetStatus(SaveProfileStatusText, Strings.ProfileSaveFailed, "WarningBrush");
        }
    }

    // ---------------------------------------------------------------- 4. player

    /// <summary>
    /// A comparison table: one row per player, the same criteria in the same order written once at the top. Our own
    /// app comes first with a discreet badge; nothing is chosen in advance and "No player" is always offered.
    /// </summary>
    private void BuildPlayerChoices()
    {
        PlayerChoices.Children.Clear();
        PlayerTableHeader.Child = null;
        if (Catalog is null || _session is null)
        {
            return;
        }

        var header = TableGrid();
        header.Margin = new Thickness(Tokens.Get<double>("MarkColumnWidth"), 0, 0, 0);
        header.Children.Add(new TextBlock { Text = Strings.PlayerColumn, Classes = { "tableHeader" }, TextAlignment = TextAlignment.Start });
        for (var f = 0; f < ShownFeatures.Count; f++)
        {
            var cell = WithTip(
                new TextBlock { Text = FeatureShortText(ShownFeatures[f]), Classes = { "tableHeader" } },
                FeatureText(ShownFeatures[f]));
            Grid.SetColumn(cell, f + 1);
            header.Children.Add(cell);
        }

        PlayerTableHeader.Child = header;

        var checkedOn = string.Empty;
        foreach (var app in Catalog.Players)
        {
            var card = app.Card!;
            checkedOn = card.CheckedOn;
            var availability = StoreAvailability.For(app, _session.Profile);
            var summary = Localize(card.Summary);
            var detail = Format(Strings.PlayerRowDetail, Format(Strings.PublisherFormat, app.Publisher), summary);
            var warning = availability == Availability.Available ? null
                : availability == Availability.NoStoreOnBox ? Strings.UnavailableNoStore : Strings.UnavailableStore;
            var stated = ShownFeatures.Where(card.Features.Contains).Select(FeatureText).ToList();
            var help = string.Join(Environment.NewLine, new[]
            {
                $"{app.Name} · {detail}",
                Format(Strings.PlayerFeaturesStated, stated.Count == 0 ? "—" : string.Join(", ", stated)),
                warning,
            }.Where(line => !string.IsNullOrEmpty(line)));
            var row = PlayerRow(app, app.Name, card.Ours, warning ?? detail, warning is null ? "MutedTextBrush" : "WarningBrush", card.Features, help);
            row.IsEnabled = availability == Availability.Available;
            PlayerChoices.Children.Add(row);
        }

        PlayerChoices.Children.Add(PlayerRow(null, Strings.PlayerNone, false, Strings.PlayerNoneDescription, "MutedTextBrush", null, Strings.PlayerNoneDescription));
        PlayerLegendText.Text = Format(Strings.PlayerLegend, checkedOn);
        if (_openedProfile is not null)
        {
            SelectPlayer(_openedProfile.Player);
        }
    }

    /// <summary>The columns shared by the header and every row: the player, then one narrow column per criterion.</summary>
    private static Grid TableGrid()
    {
        var grid = new Grid();
        grid.ColumnDefinitions.Add(new ColumnDefinition());
        var width = new GridLength(Tokens.Get<double>("CriterionWidth"));
        foreach (var _ in ShownFeatures)
        {
            grid.ColumnDefinitions.Add(new ColumnDefinition { Width = width });
        }

        return grid;
    }

    /// <summary>One selectable row: name (and badge), a one-line detail, then ✓ or — under each criterion.</summary>
    private RadioButton PlayerRow(CatalogApp? app, string name, bool ours, string detail, string detailBrush, IReadOnlyCollection<string>? features, string help)
    {
        var grid = TableGrid();
        var title = new StackPanel { Orientation = Orientation.Horizontal };
        title.Children.Add(new TextBlock { Text = name, Classes = { "choiceTitle" }, TextWrapping = TextWrapping.NoWrap, TextTrimming = TextTrimming.CharacterEllipsis });
        if (ours)
        {
            title.Children.Add(new Border
            {
                Classes = { "badge" },
                Child = new TextBlock { Text = Strings.OurAppBadge, Classes = { "small" } },
            });
        }

        var label = new StackPanel { VerticalAlignment = VerticalAlignment.Center };
        label.Children.Add(title);
        label.Children.Add(new TextBlock
        {
            Text = detail,
            Classes = { "small" },
            Foreground = BrushFor(detailBrush),
            TextWrapping = TextWrapping.NoWrap,
            TextTrimming = TextTrimming.CharacterEllipsis,
        });
        grid.Children.Add(label);

        if (features is not null)
        {
            for (var f = 0; f < ShownFeatures.Count; f++)
            {
                var has = features.Contains(ShownFeatures[f]);
                var cell = new TextBlock
                {
                    Text = has ? "✓" : "—",
                    Foreground = BrushFor(has ? "SuccessBrush" : "MutedTextBrush"),
                    FontWeight = has ? FontWeight.Bold : FontWeight.Normal,
                    HorizontalAlignment = HorizontalAlignment.Center,
                    VerticalAlignment = VerticalAlignment.Center,
                };
                Grid.SetColumn(cell, f + 1);
                grid.Children.Add(cell);
            }
        }

        var row = new RadioButton { GroupName = "player", Tag = app, Content = grid, Theme = Tokens.Get<ControlTheme>("TableRow") };
        ToolTip.SetTip(row, help);
        ToolTip.SetShowOnDisabled(row, true);
        AutomationProperties.SetName(row, name);
        AutomationProperties.SetHelpText(row, help);
        row.IsCheckedChanged += (_, _) => OnPlayerChecked();
        return row;
    }

    /// <summary>
    /// A home screen card: title (with the "our app" badge when it is ours), description, and an optional preview
    /// button. An app with an <c>infoUrl</c> opens that page in the PC's browser (nothing is embedded: the pictures
    /// belong to its publisher); otherwise embedded screenshots, if any, open in a small window.
    /// </summary>
    private StackPanel HomeCardContent(CatalogDocument catalog, CatalogRecipe home)
    {
        var app = catalog.AppOf(home);
        var description = Localize(home.Description);
        var panel = new StackPanel();
        // A wrap panel: in a narrow card the badge goes under the name instead of being cut off.
        var title = new WrapPanel();
        title.Children.Add(new TextBlock { Text = Localize(home.Title), Classes = { "choiceTitle" } });
        if (app?.Ours == true)
        {
            title.Children.Add(new Border
            {
                Classes = { "badge" },
                Child = new TextBlock { Text = Strings.OurAppBadge, Classes = { "small" } },
            });
        }

        panel.Children.Add(title);
        panel.Children.Add(WithTip(
            new TextBlock { Text = description, Classes = { "clampedOne" }, Margin = Tokens.Get<Thickness>("TextGapTop") },
            description));

        if (app is not null)
        {
            Button? preview = null;
            if (app.InfoUrl is { } info)
            {
                preview = new Button { Content = Strings.HomeScreenshots };
                preview.Click += async (_, _) => await OpenInBrowserAsync(info);
            }
            else if (LoadPreviews(app.Id) is { Count: > 0 } images)
            {
                preview = new Button { Content = Strings.HomePreview };
                preview.Click += async (_, _) => await new PreviewWindow(app.Name, images).ShowDialog(this);
            }

            if (preview is not null)
            {
                preview.Theme = Tokens.Get<ControlTheme>("Secondary");
                preview.Margin = Tokens.Get<Thickness>("StackGap");
                AutomationProperties.SetName(preview, $"{preview.Content} · {app.Name}");
                panel.Children.Add(preview);
            }
        }

        return panel;
    }

    /// <summary>Opens a catalog page in the PC's default browser. Clairbox makes no request itself.</summary>
    private async Task OpenInBrowserAsync(Uri url)
    {
        try
        {
            if (url.Scheme != Uri.UriSchemeHttps)
            {
                throw new InvalidOperationException("Only https pages are opened.");
            }

            var launcher = TopLevel.GetTopLevel(this)?.Launcher ?? throw new InvalidOperationException("No launcher.");
            if (!await launcher.LaunchUriAsync(url))
            {
                throw new InvalidOperationException("The page was not opened.");
            }
        }
        catch (Exception ex) when (ex is InvalidOperationException or IOException or Win32Exception or NotSupportedException)
        {
            await ShowMessageAsync(Strings.OpenLinkFailed);
        }
    }

    /// <summary>The screenshots embedded for an app: <c>Assets/previews/&lt;appId&gt;-1.png</c>, -2, -3...</summary>
    private static List<Bitmap> LoadPreviews(string appId)
    {
        var images = new List<Bitmap>();
        for (var n = 1; n <= 12; n++)
        {
            if (AppAssets.Load($"previews/{appId}-{n}.png") is not { } image)
            {
                break;
            }

            images.Add(image);
        }

        return images;
    }

    private void OnPlayerChecked() => UpdateNavigation();

    private string? SelectedPlayerId() =>
        (PlayerChoices.Children.OfType<RadioButton>().FirstOrDefault(choice => choice.IsChecked == true)?.Tag as CatalogApp)?.Id;

    /// <summary>
    /// The player criteria shown in the table. "In French" only helps French speakers, so it is shown in French only.
    /// </summary>
    private static IReadOnlyList<string> ShownFeatures =>
        CultureInfo.CurrentUICulture.TwoLetterISOLanguageName == "fr"
            ? PlayerFeatures.All
            : PlayerFeatures.All.Where(feature => feature != PlayerFeatures.French).ToList();

    private static string FeatureShortText(string feature) => feature switch
    {
        PlayerFeatures.Free => Strings.FeatureShortFree,
        PlayerFeatures.PaidOptions => Strings.FeatureShortPaidOptions,
        PlayerFeatures.TvGuide => Strings.FeatureShortTvGuide,
        PlayerFeatures.AmazonAppstore => Strings.FeatureShortAmazonAppstore,
        PlayerFeatures.French => Strings.FeatureShortFrench,
        PlayerFeatures.LgSamsung => Strings.FeatureShortLgSamsung,
        PlayerFeatures.ResumeOnOtherDevice => Strings.FeatureShortResume,
        PlayerFeatures.OnlineSubtitles => Strings.FeatureShortOnlineSubtitles,
        _ => Strings.FeatureShortNextEpisode,
    };

    private static string FeatureText(string feature) => feature switch
    {
        PlayerFeatures.Free => Strings.FeatureFree,
        PlayerFeatures.PaidOptions => Strings.FeaturePaidOptions,
        PlayerFeatures.TvGuide => Strings.FeatureTvGuide,
        PlayerFeatures.AmazonAppstore => Strings.FeatureAmazonAppstore,
        PlayerFeatures.French => Strings.FeatureFrench,
        PlayerFeatures.LgSamsung => Strings.FeatureLgSamsung,
        PlayerFeatures.ResumeOnOtherDevice => Strings.FeatureResume,
        PlayerFeatures.OnlineSubtitles => Strings.FeatureOnlineSubtitles,
        _ => Strings.FeatureNextEpisode,
    };

    // ---------------------------------------------------------------- 5. summary and run

    private void PrepareRunPage()
    {
        if (Catalog is null || _session is null || _nextStep > 0 || _busy)
        {
            return;
        }

        var choices = new SetupChoices(
            SelectedRecipeIds() ?? [],
            SelectedPack?.ModelList == true,
            Chosen<CatalogRecipe>(HomeChoices)?.Id,
            SelectedPlayerId(),
            Chosen<CatalogRecipe>(DnsChoices)?.Id,
            CustomDnsHostText);
        _plan = SetupPlanner.Plan(Catalog, _session.Profile, choices);

        // Turning off many services reads as one line; the other steps are listed one by one.
        var disables = _plan.Steps.Count(step => step.Step is DisablePackageStep);
        var lines = new List<string>();
        if (disables > 0)
        {
            lines.Add("• " + Format(Strings.PlanDisableMany, disables));
        }

        // The DNS host line already says the encrypted DNS is turned on, so the mode step is not listed again.
        var hasDnsHost = _plan.Steps.Any(step => step.Step is SetSettingStep { Key: "private_dns_specifier" });
        lines.AddRange(_plan.Steps
            .Where(step => step.Step is not DisablePackageStep)
            .Where(step => !(hasDnsHost && step.Step is SetSettingStep { Key: "private_dns_mode" }))
            .Select(step => "• " + DescribePlanned(step.Step)));
        SummaryText.Text = _plan.IsEmpty ? Strings.SummaryEmpty : string.Join(Environment.NewLine, lines);
        var warnings = new List<string>();
        if (_plan.Warnings.Contains(PlanWarning.LowStorage))
        {
            warnings.Add(Strings.WarningLowStorage);
        }

        if (_plan.Warnings.Contains(PlanWarning.StepsLeftOut))
        {
            warnings.Add(Strings.WarningLeftOut);
        }

        if (_plan.Warnings.Contains(PlanWarning.NoModelList))
        {
            warnings.Add(Strings.WarningNoModelList);
        }

        WarningsText.Text = string.Join(Environment.NewLine, warnings);
        RunButton.IsEnabled = !_plan.IsEmpty;
        RunButton.IsVisible = true;
        RefreshUndo();
    }

    private async void OnRunClick(object? sender, RoutedEventArgs e)
    {
        RunButton.IsVisible = false;
        _results.Clear();
        _disableLine = -1;
        _unavailable = 0;
        _disabledApplied = 0;
        _disabledKept = 0;
        _nextStep = 0;
        await ContinueRunAsync();
    }

    /// <summary>Runs the plan from <see cref="_nextStep"/>, pausing when a store page waits for the remote.</summary>
    private async Task ContinueRunAsync()
    {
        if (_engine is null || _session is null || Catalog is null || _plan is null)
        {
            return;
        }

        _busy = true;
        UpdateNavigation();
        RunProgress.IsVisible = true;
        SetStatus(RunStatusText, Strings.Running, "TextBrush");
        try
        {
            while (_nextStep < _plan.Steps.Count)
            {
                RunProgress.Value = (double)_nextStep / _plan.Steps.Count;
                var planned = _plan.Steps[_nextStep];
                var result = await _engine.ApplyStepAsync(_session.Profile, _session.DeviceId, Catalog, planned.RecipeId, planned.Step);
                _nextStep++;
                if (planned.Step is DisablePackageStep && result.Outcome != StepOutcome.Failed)
                {
                    CountDisable(result.Outcome == StepOutcome.Applied);
                    continue;
                }

                if (result.Failure == StepFailure.NoInternet)
                {
                    // The private DNS cut the connection: put the previous setting back and go on.
                    await _engine.UndoRecipeAsync(_session.Serial, _session.DeviceId, planned.RecipeId);
                    AddResult("✗ " + Strings.DnsUndone);
                    continue;
                }

                if (planned.Step is OpenAppStep open)
                {
                    var name = Catalog.FindApp(open.AppId)?.Name ?? string.Empty;
                    if (result.Outcome == StepOutcome.Applied)
                    {
                        AddResult(Format(Strings.ResultOpened, name));
                    }
                    else if (result.Failure != StepFailure.None)
                    {
                        AddResult(Format(Strings.ResultOpenFailed, name));
                    }

                    continue;
                }

                switch (result.Outcome)
                {
                    case StepOutcome.WaitingForUser:
                        _waitingApp = planned.Step is InstallAppStep install ? Catalog.FindApp(install.AppId) : null;
                        _waitingRecipe = planned.RecipeId;
                        WaitingText.Text = Format(Strings.WaitingStore, _waitingApp?.Name ?? string.Empty);
                        WaitingPanel.IsVisible = true;
                        RunStatusText.Text = string.Empty;
                        return;
                    case StepOutcome.Failed:
                        AddResult(Format(Strings.ResultFailed, DescribePlanned(planned.Step), FailureText(result)));
                        SetStatus(RunStatusText, Strings.RunStopped, "DangerBrush");
                        return;
                    case StepOutcome.Skipped when IsUnavailable(result):
                        // The box cannot do this (no store, not in its store, private DNS not offered): not "already done".
                        _unavailable++;
                        AddResult(Format(Strings.ResultUnavailable, DescribePlanned(planned.Step)));
                        break;
                    case StepOutcome.Skipped:
                        AddResult(Format(Strings.ResultSkipped, DescribePlanned(planned.Step)));
                        break;
                    default:
                        AddResult(Format(Strings.ResultApplied, DescribePlanned(planned.Step)));
                        break;
                }
            }

            RunProgress.Value = 1;
            SetStatus(RunStatusText, _unavailable > 0 ? Strings.RunDonePartial : Strings.RunDone, "SuccessBrush");
        }
        finally
        {
            _busy = false;
            RefreshUndo();
            UpdateNavigation();
        }
    }

    private async void OnConfirmInstallClick(object? sender, RoutedEventArgs e)
    {
        if (_engine is null || _session is null || _waitingApp is null || _waitingRecipe is null)
        {
            return;
        }

        ConfirmInstallButton.IsEnabled = false;
        try
        {
            if (!await _engine.ConfirmStoreInstallAsync(_session.Profile, _session.DeviceId, _waitingRecipe, _waitingApp))
            {
                SetStatus(RunStatusText, Strings.NotInstalledYet, "WarningBrush");
                return;
            }

            AddResult(Format(Strings.ResultInstalled, _waitingApp.Name));
            EndWaiting();
            await ContinueRunAsync();
        }
        finally
        {
            ConfirmInstallButton.IsEnabled = true;
        }
    }

    private async void OnSkipInstallClick(object? sender, RoutedEventArgs e)
    {
        if (_waitingApp is null)
        {
            return;
        }

        AddResult(Format(Strings.ResultPassed, _waitingApp.Name));
        EndWaiting();
        await ContinueRunAsync();
    }

    private void EndWaiting()
    {
        _waitingApp = null;
        _waitingRecipe = null;
        WaitingPanel.IsVisible = false;
    }

    private async void OnUndoClick(object? sender, RoutedEventArgs e)
    {
        if (_engine is null || _session is null)
        {
            return;
        }

        _busy = true;
        EndWaiting();
        UndoButton.IsEnabled = false;
        UpdateNavigation();
        SetStatus(RunStatusText, Strings.Undoing, "TextBrush");
        try
        {
            var report = await _engine.RollbackAsync(_session.Serial, _session.DeviceId);
            SetStatus(
                RunStatusText,
                report.Succeeded ? Strings.UndoDone : Format(Strings.UndoFailed, string.Join(", ", report.Failures)),
                report.Succeeded ? "SuccessBrush" : "DangerBrush");
            if (report.Succeeded)
            {
                // Everything is back as it was: the user may go back and choose again.
                _nextStep = 0;
                _results.Clear();
                _disableLine = -1;
                _unavailable = 0;
                _disabledApplied = 0;
                _disabledKept = 0;
                ResultsText.Text = string.Empty;
                RunProgress.IsVisible = false;
            }
        }
        finally
        {
            _busy = false;
            UndoButton.IsEnabled = true;
            RefreshUndo();
            UpdateNavigation();
        }
    }

    private void RefreshUndo()
    {
        var count = _engine is null || _session is null ? 0 : _engine.ActiveChanges(_session.DeviceId).Count;
        UndoButton.Content = Format(Strings.UndoAll, count);
        UndoButton.IsVisible = count > 0;
    }

    private void CountDisable(bool applied)
    {
        if (applied)
        {
            _disabledApplied++;
        }
        else
        {
            _disabledKept++;
        }

        var line = Format(Strings.ResultDisabled, _disabledApplied, _disabledKept);
        if (_disableLine < 0)
        {
            _disableLine = _results.Count;
            _results.Add(line);
        }
        else
        {
            _results[_disableLine] = line;
        }

        ResultsText.Text = string.Join(Environment.NewLine, _results);
    }

    private void AddResult(string line)
    {
        _results.Add(line);
        ResultsText.Text = string.Join(Environment.NewLine, _results);
    }

    private string DescribePlanned(RecipeStep step) => step switch
    {
        OpenAppStep open when Catalog?.FindApp(open.AppId) is { } opened => Format(Strings.PlanOpenApp, opened.Name),
        InstallAppStep install when Catalog?.FindApp(install.AppId) is { } app => Format(
            app.Install.Method == InstallMethods.Apk ? Strings.PlanInstallApk : Strings.PlanInstallStore, app.Name),
        DisablePackageStep disable => Format(Strings.PlanDisable, disable.Package),
        SetSettingStep { Key: "private_dns_specifier" } setting => Format(Strings.PlanDnsHost, setting.Value),
        SetSettingStep { Key: "private_dns_mode" } => Strings.PlanDnsMode,
        SetSettingStep setting => Format(Strings.PlanSetting, setting.Key, setting.Value),
        CheckInternetStep => Strings.PlanCheckInternet,
        _ => step.ToString() ?? string.Empty,
    };

    private static bool IsUnavailable(StepResult result) =>
        result.Failure is StepFailure.NoStoreOnBox or StepFailure.NotInThisStore or StepFailure.NotSupported;

    private static string FailureText(StepResult result) => result.Failure switch
    {
        StepFailure.FileNotVerified => Strings.FailFileNotVerified,
        StepFailure.Download => Strings.FailDownload,
        StepFailure.Protected => Strings.FailProtected,
        StepFailure.NotAllowed => Strings.FailNotAllowed,
        StepFailure.NotInThisStore => Strings.UnavailableStore,
        StepFailure.NoStoreOnBox => Strings.UnavailableNoStore,
        _ => Format(Strings.FailRefused, result.Detail.Trim()),
    };

    // ---------------------------------------------------------------- finish

    private async void OnFinishClick(object? sender, RoutedEventArgs e) => await CloseAccessAsync();

    /// <summary>Closes network access to the box; Back and the stepper stay locked meanwhile. True once access is closed.</summary>
    private async Task<bool> CloseAccessAsync()
    {
        if (_adb is null || _session is null)
        {
            return _session is null;
        }

        _busy = true;
        FinishButton.IsEnabled = false;
        UpdateNavigation();
        SetStatus(FinishStatusText, Strings.Closing, "TextBrush");
        var closed = false;
        try
        {
            var report = await new AdbAccessCloser(_adb, _probe).CloseAsync(
                _session.Serial,
                _session.Endpoint,
                _session.Profile.SdkLevel,
                TurnOffDebuggingBox.IsChecked == true);
            closed = report.Outcome == CloseOutcome.Closed;
            if (closed)
            {
                _session = null;
                EndWaiting();
                RunButton.IsEnabled = false;
                UndoButton.IsVisible = false;
            }

            FinishPanel.IsEnabled = !closed;
            SetStatus(
                FinishStatusText,
                closed ? Strings.Closed : Format(Strings.StillOpen, string.Join(", ", report.OpenPorts)),
                closed ? "SuccessBrush" : "DangerBrush");
        }
        finally
        {
            _busy = false;
            FinishButton.IsEnabled = true;
            UpdateNavigation();
        }

        return closed;
    }

    /// <summary>Access is always closed before quitting, even if the user just closes the window.</summary>
    protected override async void OnClosing(WindowClosingEventArgs e)
    {
        if (_session is null || _closingDone)
        {
            base.OnClosing(e);
            return;
        }

        e.Cancel = true;
        _closingDone = true;
        IsEnabled = false;
        ShowPage(PageCount - 1);
        FinishStatusText.Text = Strings.ClosingOnExit;
        try
        {
            await CloseAccessAsync();
        }
        finally
        {
            Close();
        }
    }

    // ---------------------------------------------------------------- test hooks (no behaviour of their own)

    internal int CurrentPage => _page;

    internal bool IsBusy => _busy;

    internal bool HasSession => _session is not null;

    // ---------------------------------------------------------------- helpers

    /// <summary>A choice card: a title and a description, or custom content.</summary>
    private static RadioButton Choice(string group, object? tag, string? title, string? description, EventHandler<RoutedEventArgs> onChecked, Control? content = null, bool oneLine = false)
    {
        if (content is null)
        {
            var panel = new StackPanel();
            panel.Children.Add(new TextBlock { Text = title, Classes = { "choiceTitle" } });
            panel.Children.Add(WithTip(
                new TextBlock { Text = description, Classes = { oneLine ? "clampedOne" : "clamped" }, Margin = Tokens.Get<Thickness>("TextGapTop") },
                description));
            content = panel;
        }

        var choice = new RadioButton { GroupName = group, Tag = tag, Content = content, Theme = Tokens.Get<ControlTheme>("ChoiceCard") };
        if (description is not null)
        {
            AutomationProperties.SetHelpText(choice, description);
        }

        choice.IsCheckedChanged += (sender, e) =>
        {
            if (choice.IsChecked == true)
            {
                onChecked(sender, e);
            }
        };
        return choice;
    }

    private static IBrush BrushFor(string key) => Tokens.Brush(key);

    private static void SetStatus(TextBlock target, string text, string brush)
    {
        target.Text = text;
        target.Foreground = BrushFor(brush);
    }

    /// <summary>Sets the tooltip of a control and returns it, for use inside an object tree.</summary>
    private static T WithTip<T>(T control, string? tip)
        where T : Control
    {
        ToolTip.SetTip(control, tip);
        return control;
    }

    private static string Localize(LocalizedText text) => text.For(CultureInfo.CurrentUICulture);

    private static string Describe(DiscoveredBox box)
    {
        var source = box.Source switch
        {
            DiscoverySource.PortScan => Strings.SourcePortScan,
            DiscoverySource.WirelessDebugging => Strings.SourceWireless,
            _ => Strings.SourcePairing,
        };
        return box.Name is null ? $"{box.Endpoint}  ·  {source}" : $"{box.Name}  ({box.Endpoint})  ·  {source}";
    }

    private static string Format(string template, params object[] args) =>
        string.Format(CultureInfo.CurrentCulture, template, args);
}
