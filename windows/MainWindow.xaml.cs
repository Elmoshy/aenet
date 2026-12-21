using System.Collections.ObjectModel;
using System.Diagnostics;
using System.IO;
using System.Net;
using System.Net.Http;
using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Data;
using System.Windows.Input;
using System.Windows.Interop;
using System.Windows.Media;
using System.Windows.Threading;

namespace BatV2;

public partial class MainWindow : Window
{
    [DllImport("dwmapi.dll")]
    static extern int DwmSetWindowAttribute(IntPtr h, int attr, ref int v, int size);

    readonly ObservableCollection<Row> rows = new();
    readonly Guard guard = new();
    readonly Tray tray = new();
    bool on;
    bool exiting;
    bool askingExit;
    bool hintShown;
    Row favoritePreviousSelection;
    ScrollViewer listScroll;

    // redesign state: current section, favorites filter, connection clock, diagnostics
    string currentView = "servers";
    string lastState = "Disconnected";
    bool favoritesOnly;
    Row lastSelectedRow;
    DateTime? connectedSince;
    readonly DispatcherTimer clock = new DispatcherTimer { Interval = TimeSpan.FromSeconds(1) };
    bool diagRunning;

    // subscription auto-update: chosen interval + last success per subscription
    // (keyed by a hash of the link, never the link itself). The timer keeps
    // running while the window is hidden in the tray.
    readonly SubscriptionUpdateSettings subSettings = SubscriptionUpdateStore.Load();
    readonly DispatcherTimer subTimer = new DispatcherTimer { Interval = TimeSpan.FromMinutes(1) };
    bool subBusy;               // one subscription refresh at a time, manual or automatic
    bool applyingSubSettings;   // setting the combo from code must not save again
    // the exact server objects Guard is connected through; after a subscription
    // refresh replaces the rows, their pings are still pushed for these objects
    // (matched by identity) so failover keeps choosing by measured ping
    List<Server> guardServers;

    /// True when the window is wide enough for the two column layout. Every layout switch hangs off this.
    public static readonly DependencyProperty WideProperty =
        DependencyProperty.Register(nameof(Wide), typeof(bool), typeof(MainWindow), new PropertyMetadata(false));

    public bool Wide
    {
        get => (bool)GetValue(WideProperty);
        set => SetValue(WideProperty, value);
    }

    const double WideFrom = 900;

    static Brush B(string hex) => (Brush)new BrushConverter().ConvertFromString(hex);

    public MainWindow()
    {
        InitializeComponent();
        SizeChanged += (_, _) => ApplyLayout();
        Lb.Loaded += (_, _) => { HookScroll(); UpdateFade(); };
        // every list change (add, delete, edit, reorder) also refreshes the ping
        // snapshot failover chooses from, so a removed server cannot be picked
        // on a measurement the list no longer shows
        rows.CollectionChanged += (_, __) => { PushPings(); RefreshChrome(); };
        Lb.ItemsSource = rows;
        // the All / Favorites filter is a view over the same rows; selection is
        // always mapped back to a row before anything connects or is saved
        CollectionViewSource.GetDefaultView(rows).Filter =
            o => !favoritesOnly || (o is Row r && r.S.Favorite);
        clock.Tick += (_, __) => UpdateDuration();
        subTimer.Tick += async (_, __) => await CheckSubscriptionAutoUpdateAsync();
        var loaded = Store.Load();
        int savedIndex = Store.LoadSelected();
        int selectedIndex = loaded.Count == 0 || savedIndex < 0
            ? -1
            : Math.Min(savedIndex, loaded.Count - 1);
        var selectedServer = selectedIndex >= 0 ? loaded[selectedIndex] : null;

        foreach (var s in loaded.OrderByDescending(x => x.Favorite))
            rows.Add(new Row(s));

        if (selectedServer != null)
            Lb.SelectedItem = rows.FirstOrDefault(r => ReferenceEquals(r.S, selectedServer));

        if (Lb.SelectedItem is Row initial)
            Store.SaveSelected(rows.IndexOf(initial));

        guard.Changed += (st, d, e) => Dispatcher.Invoke(() => Apply(st, d, e));
        guard.Pinned += sv => Dispatcher.Invoke(() =>
        {
            foreach (var r in rows.Where(x => ReferenceEquals(x.S, sv)).ToList()) r.Refresh();
            Save();
            RefreshChrome();
        });
        SourceInitialized += (_, _) =>
        {
            int v = 1; // dark title bar on Windows 10 and 11
            var h = new WindowInteropHelper(this).Handle;
            if (DwmSetWindowAttribute(h, 20, ref v, 4) != 0) DwmSetWindowAttribute(h, 19, ref v, 4);
        };
        tray.OpenRequested += () => Dispatcher.Invoke(RestoreFromTray);
        tray.ExitRequested += () => Dispatcher.Invoke(() => Close());
        Application.Current.SessionEnding += (_, _) => exiting = true;      // Windows is shutting down: never block it with a question

        // minimize = go to the tray (next to the clock) instead of staying in the taskbar
        StateChanged += (_, _) =>
        {
            if (WindowState != WindowState.Minimized) return;
            Hide();
            if (!hintShown)
            {
                hintShown = true;
                tray.Balloon("ÆNET", on ? "Still connected. It runs in the tray. Right click the icon to exit." : "ÆNET runs in the tray. Right click the icon to exit.");
            }
        };

        // the X asks first. A dialog cannot be shown from inside Closing (it breaks the window), so cancel and ask right after
        Closing += (_, e) =>
        {
            if (!exiting)
            {
                e.Cancel = true;
                Dispatcher.BeginInvoke(new Action(AskExit));
                return;
            }
            subTimer.Stop();
            guard.Stop();
            tray.Dispose();
        };
        Apply("Disconnected", rows.Count == 0 ? "No server selected. Click + to bring one in." : "", "");
        RefreshChrome();
        PaintFilter();
        ShowView("servers");
        ApplyLayout();
        Loaded += async (_, _) =>
        {
            subTimer.Start();
            // opening check: refresh now if the chosen period already passed
            // (or never ran); quiet, and it never blocks the window
            await CheckSubscriptionAutoUpdateAsync();
            await Task.Delay(1800);
            await CheckForUpdatesAsync(false);
        };
    }

    void Apply(string state, string detail, string error)
    {
        lastState = state;
        on = state is "Connected" or "Connecting" or "Retrying" or "Switching";
        if (HeroPower != null) HeroPower.Content = on ? "Disconnect" : "Connect";
        Status.Text = state == "Switching" ? "Switching server" : state;
        tray.SetStatus(Status.Text);
        if (state == "Disconnected")
            SubText.Text = detail.Length > 0 ? detail
                : Lb.SelectedItem is Row sel ? $"Selected: {sel.Title}"
                : rows.Count == 0 ? "No server selected. Click + to bring one in."
                : "No server selected. Choose one below.";
        else if (detail.Length > 0) SubText.Text = FormatVia(detail);
        ErrText.Text = error;
        ErrText.Visibility = error.Length > 0 ? Visibility.Visible : Visibility.Collapsed;
        // Android identity: the power circle carries the state colour (solid
        // green connected, amber while connecting/retrying/switching, plain
        // ring disconnected); the status word itself is white when connected
        // and grey when disconnected, never green text
        bool connected = state == "Connected";
        bool working = on && !connected;
        var color = connected ? "#FFFFFF" : state == "Disconnected" ? "#8A8A8A" : "#FFB300";
        Status.Foreground = B(color);
        PowerIcon.Foreground = B(connected ? "#000000" : color);
        Power.Background = B(connected ? "#2ECC71" : working ? "#1A1405" : "#0B0B0B");
        Power.BorderBrush = B(connected ? "#2ECC71" : working ? "#FFB300" : "#262626");
        if (HeroPower != null)
        {
            HeroPower.Background = B(connected ? "#2ECC71" : working ? "#FFB300" : "#FFFFFF");
            HeroPower.Foreground = B("#000000");
        }

        if (state == "Connected")
        {
            if (connectedSince == null) { connectedSince = DateTime.Now; clock.Start(); }
        }
        else if (state == "Disconnected")
        {
            connectedSince = null;
            clock.Stop();
            guardServers = null;
        }
        // Wide keeps ping/duration/cert on show in every state. Narrow follows
        // Android: disconnected is just the centred status + subtitle, and the
        // Duration/Ping/U·A row appears once connecting/connected. The cert
        // badge still shows on the server card itself while disconnected.
        if (HeroMetrics != null) HeroMetrics.Visibility = Visibility.Visible;
        if (SmallMetrics != null)
            SmallMetrics.Visibility = state == "Disconnected" ? Visibility.Collapsed : Visibility.Visible;
        UpdateDuration();
        RefreshCert();
    }

    // Guard reports the live server by raw name (flag emoji included, plus a
    // "(compat TLS n)" suffix on retries). Android shows a centred
    // "via <name> · <PROTOCOL> · <network>/<security>" line; build the same
    // from the matching row so failover to another server is named correctly
    // and no flag letters leak into the text. Display only.
    string FormatVia(string detail)
    {
        var row = rows.FirstOrDefault(r => detail == r.S.Name
            || detail.StartsWith(r.S.Name + " (compat TLS ", StringComparison.Ordinal));
        if (row == null)
        {
            // server object was replaced by a subscription refresh: strip a
            // leading flag pair so Windows does not render it as two letters
            var text = detail.TrimStart();
            if (text.Length >= 4 && char.IsSurrogatePair(text, 0) && char.IsSurrogatePair(text, 2))
                text = text.Substring(4).TrimStart();
            return "via " + text;
        }
        var via = $"via {row.Title} · {row.S.Protocol.ToUpperInvariant()} · {row.Transport}";
        int compat = detail.IndexOf(" (compat TLS ", StringComparison.Ordinal);
        if (compat >= 0) via += detail.Substring(compat);
        return via;
    }

    void UpdateDuration()
    {
        var text = connectedSince is DateTime since
            ? $"{(int)(DateTime.Now - since).TotalMinutes:00}:{(DateTime.Now - since).Seconds:00}"
            : "00:00";
        if (HeroDurationText != null) HeroDurationText.Text = text;
        if (SmallDurationText != null) SmallDurationText.Text = text;
        var sel = Lb?.SelectedItem as Row;
        var ping = sel?.Ping ?? "- ms";
        var pingBrush = sel?.PingBrush ?? B("#8A8A8A");
        if (HeroPingText != null) { HeroPingText.Text = ping; HeroPingText.Foreground = pingBrush; }
        if (SmallPingText != null) { SmallPingText.Text = ping; SmallPingText.Foreground = pingBrush; }
    }

    // Breakpoint 900. Wide (>= 900, incl. maximized): sidebar + connection
    // strip + two card columns. Narrow (< 900, down to the 360 minimum) is
    // the Android layout: wordmark header, centred connection card with a
    // big power circle, SERVERS + count left with All/Favorites and the
    // small + on the right, one card column, bottom navigation with full
    // labels. Checked widths: 360 (power 116, toolbar fits with the label,
    // "Subscriptions" fits its quarter at 10.5pt), 420 (power 132), 600
    // (power 144, same column breathing wider), 900 (wide takes over).
    // Text ellipsizes instead of pushing anything off the edge.
    void ApplyLayout()
    {
        double width = ActualWidth > 0 ? ActualWidth : Width;
        bool wide = width >= WideFrom;
        Wide = wide;
        Rail.Visibility = wide ? Visibility.Visible : Visibility.Collapsed;
        NarrowHead.Visibility = wide ? Visibility.Collapsed : Visibility.Visible;
        NarrowNav.Visibility = wide ? Visibility.Collapsed : Visibility.Visible;
        SmallHead.Visibility = wide ? Visibility.Collapsed : Visibility.Visible;
        Hero.Visibility = wide ? Visibility.Visible : Visibility.Collapsed;
        ToolbarPing.Visibility = wide ? Visibility.Visible : Visibility.Collapsed;
        // toolbar columns: wide = label | filter | + | spacer | Ping all;
        // narrow = label | (empty) | (empty) | filter right-aligned | +
        Grid.SetColumn(FilterBox, wide ? 1 : 3);
        Grid.SetColumn(AddButton, wide ? 2 : 4);
        FilterBox.HorizontalAlignment = wide ? HorizontalAlignment.Left : HorizontalAlignment.Right;
        FilterBox.Margin = wide ? new Thickness(14, 0, 0, 0) : new Thickness(0);
        ServersPage.Margin = wide ? new Thickness(22, 20, 9, 0) : new Thickness(16, 10, 16, 0);
        ToolbarGrid.Margin = wide ? new Thickness(2, 24, 13, 14) : new Thickness(2, 18, 0, 12);
        EmptyBox.Margin = wide ? new Thickness(0, 4, 13, 0) : new Thickness(0, 4, 0, 0);
        // big Android power circle, stepped so 360 keeps room for the list
        double power = width < 420 ? 116 : width < 560 ? 132 : 144;
        Power.Width = power;
        Power.Height = power;
        Power.CornerRadius = new CornerRadius(power / 2);
        PowerIcon.FontSize = power * 0.39;
        // full bottom-nav labels: smaller only where the quarter is tight
        double navFont = width < 400 ? 10.5 : 11.5;
        foreach (var btn in new[] { NNavServers, NNavSubs, NNavDiag, NNavSettings })
            btn.FontSize = navFont;
        UpdateFade();
    }

    void Nav_Click(object s, RoutedEventArgs e)
    {
        if (s is FrameworkElement el && el.Tag is string view) ShowView(view);
    }

    void ShowView(string view)
    {
        currentView = view;
        ServersPage.Visibility = view == "servers" ? Visibility.Visible : Visibility.Collapsed;
        SubsPage.Visibility = view == "subs" ? Visibility.Visible : Visibility.Collapsed;
        DiagPage.Visibility = view == "diag" ? Visibility.Visible : Visibility.Collapsed;
        SettingsPage.Visibility = view == "settings" ? Visibility.Visible : Visibility.Collapsed;
        Title = "ÆNET — " + (view == "servers" ? "Servers" : view == "subs" ? "Subscriptions"
            : view == "diag" ? "Diagnostics" : "Settings");
        foreach (var (btn, key) in new[]
        {
            (NavServers, "servers"), (NavSubs, "subs"), (NavDiag, "diag"), (NavSettings, "settings")
        })
        {
            bool active = key == view;
            btn.Background = B(active ? "#181818" : "#00000000");
            btn.Foreground = B(active ? "#FFFFFF" : "#A8A8A8");
        }
        // bottom navigation like Android: no active pill, white vs grey only
        foreach (var (btn, key) in new[]
        {
            (NNavServers, "servers"), (NNavSubs, "subs"), (NNavDiag, "diag"), (NNavSettings, "settings")
        })
        {
            bool active = key == view;
            btn.Background = B("#00000000");
            btn.Foreground = B(active ? "#FFFFFF" : "#A8A8A8");
        }
        if (view == "subs") RebuildSubs();
        RefreshChrome();
        ApplyLayout();
    }

    void Filter_Click(object s, RoutedEventArgs e)
    {
        favoritesOnly = (s as FrameworkElement)?.Tag as string == "fav";
        PaintFilter();
        var keep = Lb.SelectedItem as Row ?? lastSelectedRow;
        CollectionViewSource.GetDefaultView(rows).Refresh();
        if (Lb.SelectedItem == null)
        {
            var visible = rows.Where(r => !favoritesOnly || r.S.Favorite).ToList();
            Lb.SelectedItem = keep != null && visible.Contains(keep) ? keep : visible.FirstOrDefault();
        }
        RefreshChrome();
    }

    void PaintFilter()
    {
        foreach (var (btn, fav) in new[] { (FilterAll, false), (FilterFav, true) })
        {
            bool active = favoritesOnly == fav;
            btn.Background = B(active ? "#FFFFFF" : "#00000000");
            btn.Foreground = B(active ? "#000000" : "#8A8A8A");
        }
    }

    void Lb_SelectionChanged(object s, SelectionChangedEventArgs e)
    {
        if (Lb.SelectedItem is Row r)
        {
            lastSelectedRow = r;
            Store.SaveSelected(rows.IndexOf(r));
            if (lastState == "Disconnected" && !on) SubText.Text = $"Selected: {r.Title}";
        }
        ResetDiag();
        RefreshChrome();
    }

    // counts, empty state, certificate chips/box, settings and diagnostics headers
    void RefreshChrome()
    {
        if (Lb == null || NodeCount == null) return;
        NodeCount.Text = rows.Count.ToString(); // "SERVERS 10", like Android
        NavServerCount.Text = rows.Count.ToString();
        NavSubCount.Text = rows.Select(r => r.S.Sub).Where(u => u.Length > 0).Distinct().Count().ToString();

        int visible = rows.Count(r => !favoritesOnly || r.S.Favorite);
        EmptyBox.Visibility = visible == 0 ? Visibility.Visible : Visibility.Collapsed;
        EmptyText.Text = rows.Count == 0
            ? "No servers here yet.\nUse + to bring one in."
            : "No favorites yet.\nUse the star on a server to pin it here.";

        RefreshCert();
        RefreshSettings();
        RefreshSubSettings();
        var sel = Lb.SelectedItem as Row;
        DiagServerText.Text = sel == null
            ? "Select a server first."
            : $"Checking {sel.Title} · {sel.S.Address}:{sel.S.Port}";
        if (SubsPage.Visibility == Visibility.Visible) RebuildSubs();
        UpdateDuration();
    }

    void RefreshCert()
    {
        if (HeroCertChip == null) return;
        var sel = Lb?.SelectedItem as Row;
        foreach (var (chip, text) in new[] { (HeroCertChip, HeroCertText), (SmallCertChip, SmallCertText) })
        {
            chip.Visibility = sel == null ? Visibility.Collapsed : Visibility.Visible;
            if (sel == null) continue;
            chip.Background = sel.CertBg;
            chip.BorderBrush = sel.CertBorder;
            // tiny badge under the ping (U\u00B7A = Unverified Allowed); the
            // full certificate state is in the tooltip, never hidden
            text.Text = sel.CertBadge;
            text.Foreground = sel.CertBrush;
            chip.ToolTip = sel.CertTooltip;
        }
        CertBoxTitle.Text = sel?.CertTitle ?? "No server selected";
        CertBoxText.Text = sel?.CertDescription ?? "Add a server to see its certificate state here.";
        CertBoxIcon.Foreground = sel?.CertBrush ?? B("#8A8A8A");
    }

    void RefreshSettings()
    {
        if (SetServerText == null) return;
        var sel = Lb.SelectedItem as Row;
        SetServerText.Text = sel == null ? "No server selected" : sel.Title;
        SetAutoPin.IsChecked = sel?.S.AutoPin == true;
        SetAutoPin.IsEnabled = sel != null && sel.S.Security == "tls";
        SetFragment.IsChecked = sel?.S.Fragment == true;
        SetFragment.IsEnabled = sel != null && sel.S.Protocol != "ss";
        SetEditBtn.IsEnabled = sel != null;
        SetPinBtn.IsEnabled = sel != null;
    }

    void SetAutoPin_Click(object s, RoutedEventArgs e)
    {
        if (Lb.SelectedItem is not Row r) return;
        r.S.AutoPin = SetAutoPin.IsChecked == true;
        Save();
        ShowInfo("Saved. Reconnect to apply");
    }

    void SetFragment_Click(object s, RoutedEventArgs e)
    {
        if (Lb.SelectedItem is not Row r) return;
        r.S.Fragment = SetFragment.IsChecked == true;
        r.Refresh();
        Save();
        ShowInfo("Saved. Reconnect to apply");
    }

    void SettingsUpdates_Click(object s, RoutedEventArgs e) => CheckUpdates_Click();
    void SettingsLog_Click(object s, RoutedEventArgs e) => ShowLog();
    void SettingsAbout_Click(object s, RoutedEventArgs e) => ShowAbout();

    // ---------------------------------------------------------------- subscription auto-update
    List<string> SubUrls() =>
        rows.Select(r => r.S.Sub).Where(u => u.Length > 0).Distinct().ToList();

    SubscriptionUpdateRecord SubRecord(string url, bool create = false)
    {
        var key = SubscriptionAutoUpdate.KeyFor(url);
        if (!subSettings.Records.TryGetValue(key, out var record) && create)
            subSettings.Records[key] = record = new SubscriptionUpdateRecord();
        return record;
    }

    void SaveSubSettings(string keepUrl = null)
    {
        // drop stamps of subscriptions that no longer exist; what remains is
        // hashes and times only, never a link. keepUrl covers a subscription
        // being added right now, whose servers are not in the list yet.
        var live = new HashSet<string>(SubUrls().Select(SubscriptionAutoUpdate.KeyFor));
        if (keepUrl != null) live.Add(SubscriptionAutoUpdate.KeyFor(keepUrl));
        foreach (var key in subSettings.Records.Keys.Where(k => !live.Contains(k)).ToList())
            subSettings.Records.Remove(key);
        SubscriptionUpdateStore.Save(subSettings);
    }

    static string FormatWhen(DateTime utc)
    {
        var local = utc.ToLocalTime();
        return local.Date == DateTime.Today
            ? $"today {local:HH:mm}"
            : local.Date == DateTime.Today.AddDays(1)
                ? $"tomorrow {local:HH:mm}"
                : $"{local:d MMM HH:mm}";
    }

    // the chosen period plus last / next refresh, in Settings and on the
    // Subscriptions page; times only, never the secret link
    void RefreshSubSettings()
    {
        if (SubIntervalCombo == null) return;
        int hours = SubscriptionAutoUpdate.Normalize(subSettings.IntervalHours);
        applyingSubSettings = true;
        try
        {
            foreach (ComboBoxItem item in SubIntervalCombo.Items)
                if (int.TryParse(item.Tag as string, out var h) && h == hours)
                    SubIntervalCombo.SelectedItem = item;
        }
        finally { applyingSubSettings = false; }

        var urls = SubUrls();
        var now = DateTime.UtcNow;
        var successes = urls.Select(u => SubRecord(u)?.LastSuccessUtc)
            .Where(t => t != null).Select(t => t.Value).ToList();
        string last = successes.Count == 0 ? "never" : FormatWhen(successes.Max());
        string detail;
        if (urls.Count == 0)
            detail = "No subscriptions yet.";
        else if (hours == 0)
            detail = $"Automatic updates are off. Last updated: {last}.";
        else
        {
            var next = urls
                .Select(u => SubscriptionAutoUpdate.NextDueUtc(SubRecord(u), now, hours))
                .Where(t => t != null).Select(t => t.Value).Min();
            detail = $"Last updated: {last}. Next automatic update: " +
                     (next <= now ? "due now" : FormatWhen(next)) + ".";
        }
        SubStatusText.Text = detail;
        SubAutoText.Text = detail;
        SubAutoBtn.Content = "Auto update: " +
            SubscriptionAutoUpdate.DescribeInterval(hours).ToLowerInvariant();
    }

    async void SubInterval_Changed(object s, SelectionChangedEventArgs e)
    {
        if (applyingSubSettings) return;
        if (SubIntervalCombo.SelectedItem is not ComboBoxItem item ||
            !int.TryParse(item.Tag as string, out var hours)) return;
        subSettings.IntervalHours = SubscriptionAutoUpdate.Normalize(hours);
        SaveSubSettings();
        RefreshSubSettings();
        // a shorter period may already be due; check right away instead of
        // waiting for the next timer tick
        await CheckSubscriptionAutoUpdateAsync();
    }

    void SubAuto_Click(object s, RoutedEventArgs e) => ShowView("settings");

    /// Refreshes every subscription whose period has passed. Quiet by
    /// design: no dialogs, no error text, old servers stay on failure, and
    /// the live connection (Guard's own snapshot) is never touched.
    async Task CheckSubscriptionAutoUpdateAsync()
    {
        int hours = SubscriptionAutoUpdate.Normalize(subSettings.IntervalHours);
        // IsEnabled is false while a modal dialog (edit server, confirm) is
        // open; never swap the list under it — the next tick retries
        if (hours == 0 || subBusy || !IsEnabled) return;
        var now = DateTime.UtcNow;
        var due = SubUrls()
            .Where(u => SubscriptionAutoUpdate.IsDue(SubRecord(u), now, hours))
            .ToList();
        foreach (var url in due)
            await SubscribeAsync(url, quiet: true);
        if (due.Count > 0) RefreshSubSettings();
    }

    // subscription cards are derived from the servers that carry a subscription
    // url; only the host is shown, never the full (secret) link
    void RebuildSubs()
    {
        if (SubsList == null) return;
        SubsList.Children.Clear();
        var urls = SubUrls();
        SubsEmpty.Visibility = urls.Count == 0 ? Visibility.Visible : Visibility.Collapsed;
        foreach (var url in urls)
        {
            int count = rows.Count(r => r.S.Sub == url);
            string host = Uri.TryCreate(url, UriKind.Absolute, out var uri) ? uri.Host : "Subscription";
            var grid = new Grid();
            grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
            grid.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
            var texts = new StackPanel();
            texts.Children.Add(new TextBlock { Text = host, Foreground = Brushes.White, FontSize = 15.5, FontWeight = FontWeights.Bold, TextTrimming = TextTrimming.CharacterEllipsis });
            var updated = SubRecord(url)?.LastSuccessUtc;
            texts.Children.Add(new TextBlock
            {
                Text = (count == 1 ? "1 server" : $"{count} servers") +
                       (updated == null ? " · not updated yet" : $" · updated {FormatWhen(updated.Value)}"),
                Foreground = B("#8A8A8A"), FontSize = 12.5, Margin = new Thickness(0, 6, 0, 0),
                TextWrapping = TextWrapping.Wrap
            });
            grid.Children.Add(texts);
            var update = new Button
            {
                Content = "Update",
                Tag = url,
                Style = (Style)FindResource("PillGhost"),
                VerticalAlignment = VerticalAlignment.Center
            };
            update.Click += SubUpdate_Click;
            Grid.SetColumn(update, 1);
            grid.Children.Add(update);
            SubsList.Children.Add(new Border
            {
                Background = B("#0B0B0B"), BorderBrush = B("#262626"), BorderThickness = new Thickness(1.5),
                CornerRadius = new CornerRadius(16), Padding = new Thickness(16), Margin = new Thickness(0, 0, 0, 12),
                Child = grid
            });
        }
    }

    async void SubUpdate_Click(object s, RoutedEventArgs e)
    {
        if (s is Button btn && btn.Tag is string url)
        {
            btn.IsEnabled = false;
            btn.Content = "Updating…";
            await SubscribeAsync(url);
            RebuildSubs();
        }
    }

    // ---------------------------------------------------------------- diagnostics
    void SetDiagStep(Border dot, TextBlock icon, TextBlock text, string state, string message)
    {
        var (fg, line, glyph) = state switch
        {
            "ok" => ("#2ECC71", "#1E4D30", "✓"),
            "warn" => ("#FFB300", "#4D3A00", "!"),
            "err" => ("#FF5252", "#5C1F1F", "×"),
            "run" => ("#FFFFFF", "#FFFFFF", "…"),
            _ => ("#8A8A8A", "#262626", "·")
        };
        dot.BorderBrush = B(line);
        dot.Background = B(state == "idle" ? "#00000000" : "#0B0B0B");
        icon.Text = glyph;
        icon.Foreground = B(fg);
        text.Text = message;
    }

    void ResetDiag()
    {
        if (DiagDnsDot == null || diagRunning) return;
        SetDiagStep(DiagDnsDot, DiagDnsIcon, DiagDnsText, "idle", "Waiting");
        SetDiagStep(DiagTcpDot, DiagTcpIcon, DiagTcpText, "idle", "Waiting");
        SetDiagStep(DiagTlsDot, DiagTlsIcon, DiagTlsText, "idle", "Waiting");
        SetDiagStep(DiagProxyDot, DiagProxyIcon, DiagProxyText, "idle", "Waiting");
        DiagVerdict.Visibility = Visibility.Collapsed;
    }

    void DiagVerdictShow(string title, string message, string color, string line, string bg)
    {
        DiagVerdictTitle.Text = title;
        DiagVerdictTitle.Foreground = B(color);
        DiagVerdictText.Text = message;
        DiagVerdict.BorderBrush = B(line);
        DiagVerdict.Background = B(bg);
        DiagVerdict.Visibility = Visibility.Visible;
    }

    /// real checks only: DNS, TCP, the presented certificate, and the live tunnel.
    /// An unverified certificate is reported, never blocked.
    async void DiagRun_Click(object s, RoutedEventArgs e)
    {
        if (diagRunning) return;
        if (Lb.SelectedItem is not Row r)
        {
            DiagVerdictShow("No server selected", "Pick a server in the Servers list, then run diagnostics again.",
                "#FFB300", "#4D3A00", "#1A1405");
            return;
        }
        diagRunning = true;
        DiagRun.IsEnabled = false;
        DiagRun.Content = "Checking…";
        DiagVerdict.Visibility = Visibility.Collapsed;
        try
        {
            var srv = r.S;
            SetDiagStep(DiagDnsDot, DiagDnsIcon, DiagDnsText, "run", "Checking…");
            if (IPAddress.TryParse(srv.Address, out _))
                SetDiagStep(DiagDnsDot, DiagDnsIcon, DiagDnsText, "ok", "IP address, no DNS needed");
            else
            {
                try
                {
                    var lookup = Dns.GetHostAddressesAsync(srv.Address);
                    if (await Task.WhenAny(lookup, Task.Delay(5000)) != lookup)
                        SetDiagStep(DiagDnsDot, DiagDnsIcon, DiagDnsText, "err", "DNS did not answer in time");
                    else
                    {
                        var addrs = await lookup;
                        SetDiagStep(DiagDnsDot, DiagDnsIcon, DiagDnsText,
                            addrs.Length > 0 ? "ok" : "err",
                            addrs.Length > 0 ? $"{srv.Address} resolved to {addrs[0]}" : "No address found for this host");
                    }
                }
                catch (Exception ex)
                {
                    SetDiagStep(DiagDnsDot, DiagDnsIcon, DiagDnsText, "err", $"DNS failed: {ex.Message}");
                }
            }

            SetDiagStep(DiagTcpDot, DiagTcpIcon, DiagTcpText, "run", "Checking…");
            int tcp = await Engine.TcpPingAsync(srv.Address, srv.Port);
            if (tcp < 0)
            {
                SetDiagStep(DiagTcpDot, DiagTcpIcon, DiagTcpText, "err", "Could not open a TCP connection");
                SetDiagStep(DiagTlsDot, DiagTlsIcon, DiagTlsText, "err", "Not checked — the server is unreachable");
                SetDiagStep(DiagProxyDot, DiagProxyIcon, DiagProxyText, "err", "Not checked — the server is unreachable");
                DiagVerdictShow("Server unreachable",
                    "The server did not answer. Pick another server, or update your subscriptions to get fresh ones.",
                    "#FF5252", "#5C1F1F", "#1A0707");
                return;
            }
            SetDiagStep(DiagTcpDot, DiagTcpIcon, DiagTcpText, "ok", $"Reachable in {tcp} ms");

            SetDiagStep(DiagTlsDot, DiagTlsIcon, DiagTlsText, "run", "Checking…");
            bool certWarn = false;
            if (srv.Security == "reality")
                SetDiagStep(DiagTlsDot, DiagTlsIcon, DiagTlsText, "ok", "REALITY handshake, no certificate involved");
            else if (srv.Security != "tls")
                SetDiagStep(DiagTlsDot, DiagTlsIcon, DiagTlsText, "ok", "No TLS, so there is no certificate to verify");
            else
            {
                try
                {
                    var cert = await CertFetcher.FetchAsync(srv.Address, srv.Port,
                        srv.Sni.Length > 0 ? srv.Sni : srv.Address);
                    var pins = ConfigBuilder.NormalizePin(srv.Pin)
                        .Split(new[] { ',' }, StringSplitOptions.RemoveEmptyEntries);
                    if (pins.Length > 0 && pins.Contains(cert.Hash))
                        SetDiagStep(DiagTlsDot, DiagTlsIcon, DiagTlsText, "ok",
                            $"Matches the pinned certificate · valid until {cert.NotAfter:yyyy-MM-dd}");
                    else if (pins.Length > 0)
                    {
                        certWarn = true;
                        SetDiagStep(DiagTlsDot, DiagTlsIcon, DiagTlsText, "warn",
                            "The presented certificate differs from the pinned one");
                    }
                    else if (cert.Bad)
                    {
                        certWarn = true;
                        SetDiagStep(DiagTlsDot, DiagTlsIcon, DiagTlsText, "warn",
                            "Certificate could not be verified — the connection passes anyway, by your setting");
                    }
                    else
                        SetDiagStep(DiagTlsDot, DiagTlsIcon, DiagTlsText, "ok",
                            $"Certificate verifies normally · valid until {cert.NotAfter:yyyy-MM-dd}");
                }
                catch (Exception ex)
                {
                    certWarn = true;
                    SetDiagStep(DiagTlsDot, DiagTlsIcon, DiagTlsText, "warn",
                        $"TLS check did not complete: {ex.Message}");
                }
            }

            bool proxyChecked = on;
            bool proxyOk = false;
            if (!on)
                SetDiagStep(DiagProxyDot, DiagProxyIcon, DiagProxyText, "idle",
                    "Connect first to test through the proxy");
            else
            {
                SetDiagStep(DiagProxyDot, DiagProxyIcon, DiagProxyText, "run", "Checking…");
                proxyOk = await Engine.HealthAsync();
                SetDiagStep(DiagProxyDot, DiagProxyIcon, DiagProxyText, proxyOk ? "ok" : "err",
                    proxyOk ? "The live tunnel answers" : "The live tunnel did not answer");
            }

            if (proxyChecked && !proxyOk)
                DiagVerdictShow("Tunnel not answering",
                    "The server is reachable, but traffic through the live tunnel did not answer. ÆNET keeps retrying and will switch servers on its own.",
                    "#FF5252", "#5C1F1F", "#1A0707");
            else if (certWarn)
                DiagVerdictShow("Works — certificate unverified",
                    "The server answers. The certificate could not be verified, and the connection passes anyway because that is how you set ÆNET up. Nothing was blocked.",
                    "#FFB300", "#4D3A00", "#1A1405");
            else
                DiagVerdictShow("All good",
                    proxyChecked
                        ? "DNS, TCP, TLS and the proxy all answer normally."
                        : "DNS, TCP and TLS answer normally. Connect to also test through the proxy.",
                    "#2ECC71", "#1E4D30", "#07170D");
        }
        catch (Exception ex)
        {
            DiagVerdictShow("Diagnostics failed", ex.Message, "#FF5252", "#5C1F1F", "#1A0707");
        }
        finally
        {
            diagRunning = false;
            DiagRun.IsEnabled = true;
            DiagRun.Content = "Run diagnostics";
        }
    }

    void HookScroll()
    {
        if (listScroll != null) return;
        listScroll = FindScroll(Lb);
        if (listScroll == null) return;
        listScroll.ScrollChanged += (_, __) => UpdateFade();
        UpdateFade();
    }

    static ScrollViewer FindScroll(DependencyObject root)
    {
        for (int i = 0; i < VisualTreeHelper.GetChildrenCount(root); i++)
        {
            var child = VisualTreeHelper.GetChild(root, i);
            if (child is ScrollViewer sv) return sv;
            var found = FindScroll(child);
            if (found != null) return found;
        }
        return null;
    }

    // the list has no scrollbar at all, so the fade at its bottom edge is the only sign that more is below
    void UpdateFade()
    {
        if (Fade == null) return;
        bool more = listScroll != null && listScroll.ScrollableHeight - listScroll.VerticalOffset > 0.5;
        Fade.Visibility = more ? Visibility.Visible : Visibility.Collapsed;
    }

    void AskExit()
    {
        if (askingExit) return;
        askingExit = true;
        try
        {
            var msg = on ? "The connection will stop." : "ÆNET will close.";
            if (Dlg.Confirm(this, "Exit ÆNET", msg, "Yes", "No")) { exiting = true; Close(); }
        }
        finally { askingExit = false; }
    }

    public void RestoreFromTray()
    {
        Show();
        if (WindowState == WindowState.Minimized) WindowState = WindowState.Normal;
        Activate();
        Topmost = true;       // makes Windows really bring it to the front
        Topmost = false;
        Focus();
        // the timer already runs in the tray; this also catches a period that
        // passed while the machine slept
        _ = CheckSubscriptionAutoUpdateAsync();
    }

    void Power_Up(object s, MouseButtonEventArgs e)
    {
        if (on) { guard.Stop(); return; }
        // map the visible selection back to the full list: the favorites filter
        // must never change which server actually connects
        if (Lb.SelectedItem is not Row sel)
        {
            Apply("Disconnected", rows.Count == 0
                ? "No server selected. Click + to bring one in."
                : "No server selected. Choose one below.", "");
            return;
        }
        int index = rows.IndexOf(sel);
        Store.SaveSelected(index);
        guardServers = rows.Select(r => r.S).ToList();
        guard.Start(guardServers, index, PingSnapshot());
    }

    // the latest known ping per server, exactly as the rows show it: null while
    // unmeasured, still measuring, or failed. Failover picks from this and
    // nothing else, so it can never act on an invented measurement.
    Dictionary<Server, int?> PingSnapshot()
    {
        var snapshot = new Dictionary<Server, int?>();
        foreach (var r in rows) snapshot[r.S] = r.PingMs;
        // Guard may still hold server objects a subscription refresh replaced
        // in the list; give those objects the ping of their identical row so
        // failover (lowest ping over 30 Mbps) keeps working after a refresh
        if (guardServers != null)
            foreach (var s in guardServers)
                if (!snapshot.ContainsKey(s))
                    snapshot[s] = rows.FirstOrDefault(r => r.S.SameAs(s))?.PingMs;
        return snapshot;
    }

    void PushPings() => guard.UpdatePings(PingSnapshot());

    void Save() => Store.Save(rows.Select(r => r.S));

    void SortRowsPreservingSelection(Row selected = null) =>
        ReorderRows(rows.OrderByDescending(r => r.S.Favorite).ToList(), selected);

    // after a ping measurement the fastest measured server is first, full stop:
    // this order wins over favorites-first until the next favorite toggle / add /
    // restart regroups favorites (stably, so the ping order survives inside each
    // group). Failed and unmeasured servers go last, keeping their relative order;
    // favorites only break ties, and the favorites filter is untouched, so in the
    // favorites view the fastest favorite is first. Selection is restored by
    // object, never swapped for the fastest server, and the live connection is
    // not touched: Guard holds its own snapshot list and index.
    void SortRowsByPingPreservingSelection() =>
        ReorderRows(rows
            .OrderBy(r => r.PingMs ?? int.MaxValue)
            .ThenByDescending(r => r.S.Favorite)
            .ToList(), null);

    void ReorderRows(List<Row> ordered, Row selected)
    {
        selected ??= Lb.SelectedItem as Row;

        for (int i = 0; i < ordered.Count; i++)
        {
            int current = rows.IndexOf(ordered[i]);
            if (current != i) rows.Move(current, i);
        }

        if (selected != null && rows.Contains(selected))
            Lb.SelectedItem = selected;

        if (Lb.SelectedItem is Row selectedRow)
            Store.SaveSelected(rows.IndexOf(selectedRow));
    }

    void Favorite_PreviewMouseLeftButtonDown(object sender, MouseButtonEventArgs e)
    {
        favoritePreviousSelection = Lb.SelectedItem as Row;
    }

    void Favorite_Click(object sender, RoutedEventArgs e)
    {
        if (sender is not FrameworkElement element || element.DataContext is not Row r)
            return;

        var selected = favoritePreviousSelection ?? Lb.SelectedItem as Row;
        favoritePreviousSelection = null;

        r.S.Favorite = !r.S.Favorite;
        r.Refresh();
        SortRowsPreservingSelection(selected);
        Save();
        if (favoritesOnly)
        {
            CollectionViewSource.GetDefaultView(rows).Refresh();
            if (Lb.SelectedItem == null)
                Lb.SelectedItem = rows.FirstOrDefault(x => x.S.Favorite);
        }
        RefreshChrome();
    }

    int AddServers(IEnumerable<Server> list)
    {
        int n = 0;
        foreach (var s in list)
            if (!rows.Any(r => r.S.SameAs(s))) { rows.Add(new Row(s)); n++; }

        SortRowsPreservingSelection();
        Save();

        if (Lb.SelectedItem == null)
            Lb.SelectedItem = rows.FirstOrDefault(x => !favoritesOnly || x.S.Favorite);

        if (Lb.SelectedItem is Row current)
            Store.SaveSelected(rows.IndexOf(current));
        RefreshChrome();

        return n;
    }

    void ShowInfo(string text, bool error = false)
    {
        if (on) return; // do not hide the live connection message
        SubText.Text = error ? "" : text;
        ErrText.Text = error ? text : "";
        ErrText.Visibility = error ? Visibility.Visible : Visibility.Collapsed;
    }

    // ---------------------------------------------------------------- add / import
    async void Paste()
    {
        string t = "";
        try { t = Clipboard.GetText(); } catch { }
        if (string.IsNullOrWhiteSpace(t)) { ShowInfo("Clipboard is empty", true); return; }
        await ImportAsync(t);
    }

    /// a single http(s) link is a subscription, anything else is parsed as server links
    async Task ImportAsync(string text)
    {
        var t = (text ?? "").Trim();
        if ((t.StartsWith("http://") || t.StartsWith("https://")) && t.IndexOfAny(new[] { ' ', '\n', '\r', '\t' }) < 0)
        {
            await SubscribeAsync(t);
            return;
        }
        var (ok, bad) = LinkParser.ParseAll(t);
        if (ok.Count == 0)
        {
            ShowInfo(bad.Count > 0 ? bad[0] : "Copy a vless / vmess / trojan / ss link first then press +", true);
            return;
        }
        ShowInfo($"Added {AddServers(ok)} server(s)");
    }

    async void TypeLink()
    {
        var t = Dlg.Ask(this, "Add link", "Paste a vless, vmess, trojan or ss link, or a subscription link", "Add");
        if (!string.IsNullOrWhiteSpace(t)) await ImportAsync(t);
    }

    async void ImportFile()
    {
        var dlg = new Microsoft.Win32.OpenFileDialog { Filter = "All files|*.*" };
        if (dlg.ShowDialog(this) != true) return;
        try
        {
            var text = System.IO.File.ReadAllText(dlg.FileName);
            if (text.Length > 1_000_000) text = text.Substring(0, 1_000_000);
            await ImportAsync(text);
        }
        catch (Exception ex) { ShowInfo(ex.Message, true); }
    }

    /// Fetches one subscription and replaces its servers. The old servers
    /// are removed only after the new list arrived and parsed, so any
    /// failure keeps them. Servers that stay keep their pin, fragment,
    /// auto-pin, favorite, measured ping and place in the list (so a ping
    /// ordering survives); brand-new servers go to the end. The selected
    /// server is re-selected by identity, and a live connection is never
    /// touched: Guard keeps its own snapshot. quiet = automatic refresh:
    /// no messages at all, success or failure.
    async Task<bool> SubscribeAsync(string url, bool quiet = false)
    {
        if (subBusy)
        {
            if (!quiet) ShowInfo("A subscription update is already running");
            return false;
        }
        subBusy = true;
        try
        {
            if (!url.StartsWith("http://") && !url.StartsWith("https://")) throw new FormatException("not an http link");
            var record = SubRecord(url, create: true);
            record.LastAttemptUtc = DateTime.UtcNow;
            SaveSubSettings(url);
            using var http = new HttpClient { Timeout = TimeSpan.FromSeconds(15) };
            http.DefaultRequestHeaders.UserAgent.ParseAdd("BatV2/1.0");
            using var response = await http.GetAsync(url, HttpCompletionOption.ResponseHeadersRead);
            response.EnsureSuccessStatusCode();
            if (response.Content.Headers.ContentLength is long length && length > 2_000_000)
                throw new FormatException("subscription too large");
            using var stream = await response.Content.ReadAsStreamAsync();
            using var reader = new StreamReader(stream, System.Text.Encoding.UTF8);
            var body = new System.Text.StringBuilder();
            var buffer = new char[8192];
            var total = 0;
            while (true)
            {
                var read = await reader.ReadAsync(buffer, 0, buffer.Length);
                if (read == 0) break;
                total += read;
                if (total > 2_000_000) throw new FormatException("subscription too large");
                body.Append(buffer, 0, read);
            }
            var text = body.ToString();
            var (ok, _) = LinkParser.ParseAll(LinkParser.DecodeSubscription(text));
            if (ok.Count == 0) throw new FormatException("no servers in this subscription");

            var beforeRows = rows.ToList();
            var selectedServer = (Lb.SelectedItem as Row)?.S;
            var old = rows.Where(r => r.S.Sub == url).Select(r => r.S).ToList();
            bool selectedWasInSubscription = selectedServer != null &&
                old.Any(x => ReferenceEquals(x, selectedServer));

            foreach (var r in rows.Where(r => r.S.Sub == url).ToList())
                rows.Remove(r);
            foreach (var sv in ok)
            {
                sv.Sub = url;
                var o = old.FirstOrDefault(x => x.SameAs(sv));      // keep the choices of servers that stay
                if (o != null)
                {
                    if (sv.Pin.Length == 0) sv.Pin = o.Pin;
                    sv.Fragment |= o.Fragment;
                    sv.AutoPin = o.AutoPin;
                    sv.Favorite = o.Favorite;
                }
            }
            AddServers(ok);

            // carry the measured ping over to the replacement row (a finished
            // measurement only, never a stuck "..."), then put every server
            // that existed before back in its old place
            foreach (var r in rows)
            {
                var before = beforeRows.FirstOrDefault(x => x.S.SameAs(r.S));
                if (before != null && (before.PingMs.HasValue || before.Ping == "fail"))
                    r.Ping = before.Ping;
            }
            if (old.Count > 0)
            {
                var ordered = rows
                    .OrderBy(r =>
                    {
                        int i = beforeRows.FindIndex(x => x.S.SameAs(r.S));
                        return i >= 0 ? i : beforeRows.Count + rows.IndexOf(r);
                    })
                    .ToList();
                var keep = selectedWasInSubscription
                    ? rows.FirstOrDefault(r => r.S.SameAs(selectedServer))
                    : Lb.SelectedItem as Row;
                ReorderRows(ordered, keep);
                if (keep != null) Lb.SelectedItem = keep;
            }
            else if (selectedWasInSubscription)
            {
                var replacement = rows.FirstOrDefault(r => r.S.SameAs(selectedServer));
                if (replacement != null)
                {
                    Lb.SelectedItem = replacement;
                    Store.SaveSelected(rows.IndexOf(replacement));
                }
            }
            PushPings();
            RefreshChrome();

            record.LastSuccessUtc = DateTime.UtcNow;
            record.LastAttemptUtc = record.LastSuccessUtc;
            SaveSubSettings(url);
            RefreshSubSettings();
            if (SubsPage.Visibility == Visibility.Visible) RebuildSubs();
            if (!quiet) ShowInfo($"Subscription: {ok.Count} server(s)");
            return true;
        }
        catch (Exception ex)
        {
            // old servers are still in the list; automatic refresh stays
            // silent and retries after the cooldown, never in a nag loop
            if (!quiet) ShowInfo(ex.Message, true);
            return false;
        }
        finally { subBusy = false; }
    }

    async void Sub_Click(object s, RoutedEventArgs e)
    {
        var url = Dlg.Ask(this, "Add subscription", "Paste the subscription link", "Add");
        if (!string.IsNullOrWhiteSpace(url)) await SubscribeAsync(url);
    }

    async void UpdateSubs_Click(object s, RoutedEventArgs e)
    {
        var urls = SubUrls();
        if (urls.Count == 0) { ShowInfo("No subscriptions yet"); return; }
        ShowInfo("Updating...");
        int ok = 0;
        foreach (var u in urls) if (await SubscribeAsync(u)) ok++;
        if (ok == urls.Count) ShowInfo($"Updated {ok} subscription(s)");
    }

    // ---------------------------------------------------------------- menus
    void ShowMenu(FrameworkElement anchor, PlacementMode mode, params (string Text, Action Do)[] items)
    {
        var m = new ContextMenu { PlacementTarget = anchor, Placement = mode };
        foreach (var it in items)
        {
            var act = it.Do;
            var mi = new MenuItem { Header = it.Text };
            mi.Click += (_, __) => act();
            m.Items.Add(mi);
        }
        m.IsOpen = true;
    }

    void Add_Click(object s, RoutedEventArgs e) => ShowAddMenu(AddButton, PlacementMode.Bottom);

    void ShowAddMenu(FrameworkElement anchor, PlacementMode mode) => ShowMenu(anchor, mode,
        ("Paste from clipboard", Paste), ("Type a link", TypeLink), ("Import file", ImportFile),
        ("New empty server", () => New_Click(null, null)), ("Add subscription", () => Sub_Click(null, null)));

    void HeroPower_Click(object s, RoutedEventArgs e) => Power_Up(s, null);

    void More_Click(object s, RoutedEventArgs e) => ShowMenu((FrameworkElement)s, PlacementMode.Bottom,
        ("Add subscription", () => Sub_Click(null, null)), ("Update subscriptions", () => UpdateSubs_Click(null, null)),
        ("Check for updates", CheckUpdates_Click), ("Core log", ShowLog), ("About", ShowAbout));

    void CheckUpdates_Click() => _ = CheckForUpdatesAsync(true);

    async Task CheckForUpdatesAsync(bool manual)
    {
        bool userAcceptedUpdate = false;
        try
        {
            var release = await UpdateManager.CheckAsync(() => on);
            var current = UpdateManager.CurrentVersion;
            if (release.Version.CompareTo(current) <= 0)
            {
                if (manual) Dlg.Info(this, "ÆNET is up to date", $"You are using version {current}");
                return;
            }

            var notes = string.IsNullOrWhiteSpace(release.Notes) ? "No release notes were provided" : release.Notes.Trim();
            if (notes.Length > 1200) notes = notes.Substring(0, 1200) + "…";
            var prompt = $"Version {release.Version} is available\nCurrent version: {current}\n\n{notes}\n\nDownload and verify the update?";
            if (!Dlg.Confirm(this, "ÆNET update available", prompt, "Download", "Later")) return;
            userAcceptedUpdate = true;

            var installer = await UpdateManager.DownloadAndVerifyAsync(release, () => on);
            if (!Dlg.Confirm(this, "Update verified", $"SHA-256 verification succeeded for {release.InstallerName}\n\nRun the installer now? ÆNET will close during installation", "Install", "Later"))
            {
                try { File.Delete(installer); } catch { }
                return;
            }

            Process.Start(new ProcessStartInfo { FileName = installer, UseShellExecute = true });
            exiting = true;
            Close();
        }
        catch (Exception ex)
        {
            if (manual || userAcceptedUpdate) Dlg.Info(this, "Update check failed", ex.Message);
        }
    }
    void ShowLog()
    {
        string text;
        try
        {
            using var fs = new FileStream(Engine.LogPath, FileMode.Open, FileAccess.Read, FileShare.ReadWrite | FileShare.Delete);
            using var sr = new StreamReader(fs);
            text = sr.ReadToEnd();
        }
        catch { text = ""; }
        if (text.Length > 40_000) text = text.Substring(text.Length - 40_000);
        Dlg.Text(this, "Core log", text.Length == 0 ? "(empty. The log exists while the tunnel runs)" : text);
    }

    void ShowAbout()
    {
        var v = System.Reflection.Assembly.GetExecutingAssembly().GetName().Version;
        Dlg.Info(this, "About ÆNET", $"Version {v.Major}.{v.Minor}.{v.Build}\n\nVLESS, VMess, Trojan and Shadowsocks over the Xray core.");
    }

    // ---------------------------------------------------------------- delete
    void DeleteRow(Row r)
    {
        if (!Dlg.Confirm(this, "Delete server", $"Delete \"{r.S.Name}\"?", "Delete", "Cancel", true)) return;
        int i = rows.IndexOf(r);
        rows.Remove(r);
        Save();
        var visible = rows.Where(x => !favoritesOnly || x.S.Favorite).ToList();
        Lb.SelectedItem = visible.Count == 0 ? null
            : visible[Math.Min(Math.Max(i, 0), visible.Count - 1)];
        Store.SaveSelected(Lb.SelectedItem is Row current ? rows.IndexOf(current) : -1);
        if (!on) Apply("Disconnected", "", "");
        RefreshChrome();
    }

    void Delete_Click(object s, RoutedEventArgs e)
    {
        if (Lb.SelectedItem is Row r) DeleteRow(r);
    }

    void DeleteAll_Click(object s, RoutedEventArgs e)
    {
        if (rows.Count == 0) return;
        if (!Dlg.Confirm(this, "Delete all", "Delete all servers?", "Delete all", "Cancel", true)) return;
        rows.Clear();
        Save();
        Lb.SelectedItem = null;
        Store.SaveSelected(-1);
        if (!on) Apply("Disconnected", "", "");
        RefreshChrome();
    }

    void RowDelete_Click(object s, RoutedEventArgs e) { if (((FrameworkElement)s).DataContext is Row r) DeleteRow(r); }
    void RowEdit_Click(object s, RoutedEventArgs e) { if (((FrameworkElement)s).DataContext is Row r) Edit(r); }
    async void RowPing_Click(object s, RoutedEventArgs e) { if (((FrameworkElement)s).DataContext is Row r) await PingRow(r); }
    void RowShare_Click(object s, RoutedEventArgs e) { if (((FrameworkElement)s).DataContext is Row r) Dlg.Share(this, r.S); }
    void Share_Click(object s, RoutedEventArgs e) { if (Lb.SelectedItem is Row r) Dlg.Share(this, r.S); }

    void Item_Right(object s, MouseButtonEventArgs e)
    {
        if (s is ListBoxItem it) it.IsSelected = true;
    }

    /// real delay through a private xray (also pins the certificate when needed), plain TCP when xray.exe is missing
    async Task MeasurePing(Row r)
    {
        r.Ping = "...";
        PushPings(); // the old value is gone from the row, so failover must not use it either
        int ms = await Engine.RealDelayAsync(r.S);
        if (ms == -2) ms = await Engine.TcpPingAsync(r.S.Address, r.S.Port);
        r.Ping = ms < 0 ? "fail" : $"{ms} ms";
        r.Refresh();
        PushPings(); // failover now chooses from this freshest measurement
    }

    // a single ping re-sorts too, once its result is in; servers not measured yet
    // (or still measuring) sink to the end until their own result lands
    async Task PingRow(Row r)
    {
        await MeasurePing(r);
        SortRowsByPingPreservingSelection();
        Save();
        RefreshChrome();
    }

    // sort only after every measurement finished, never midway through the batch;
    // Save() then persists the new list order (and the selected index was already
    // re-saved by the reorder), favorites and server data ride along unchanged
    async void PingAll_Click(object s, RoutedEventArgs e)
    {
        await Task.WhenAll(rows.ToList().Select(MeasurePing));
        SortRowsByPingPreservingSelection();
        Save();
        RefreshChrome();
    }

    async void PingOne_Click(object s, RoutedEventArgs e)
    {
        if (Lb.SelectedItem is Row r) await PingRow(r);
    }

    void Edit(Row r)
    {
        int i = rows.IndexOf(r);
        var edited = ServerEditor.Show(this, r.S);
        if (edited == null) return;
        edited.Favorite = r.S.Favorite;
        rows[i] = new Row(edited);
        Lb.SelectedItem = rows[i];
        Store.SaveSelected(i);
        Save();
        RefreshChrome();
        ShowInfo("Saved. Reconnect to apply");
    }

    void Edit_Click(object s, RoutedEventArgs e)
    {
        if (Lb.SelectedItem is Row r) Edit(r);
    }

    void New_Click(object s, RoutedEventArgs e)
    {
        var n = ServerEditor.Show(this, null);
        if (n == null) return;
        ShowInfo(AddServers(new[] { n }) > 0 ? "Server added" : "This server already exists");
    }

    static bool InButton(object o)
    {
        var d = o as DependencyObject;
        while (d != null)
        {
            if (d is ButtonBase) return true;
            d = d is Visual ? VisualTreeHelper.GetParent(d) : LogicalTreeHelper.GetParent(d);
        }
        return false;
    }

    void Lb_DoubleClick(object s, MouseButtonEventArgs e)
    {
        if (Lb.SelectedItem != null && !InButton(e.OriginalSource)) Edit_Click(s, e);
    }

    async void Pin_Click(object s, RoutedEventArgs e)
    {
        if (Lb.SelectedItem is not Row r) return;
        try
        {
            var c = await CertFetcher.FetchAsync(r.S.Address, r.S.Port, r.S.Sni.Length > 0 ? r.S.Sni : r.S.Address);
            var msg = $"Subject: {c.Subject}\nIssuer: {c.Issuer}\nValid until: {c.NotAfter:yyyy-MM-dd}\n\n" +
                      "Pinning trusts THIS certificate only, even if expired. The app already does this by itself when the normal check fails. Use this to force it on a network you trust.";
            if (!Dlg.Confirm(this, "Pin certificate", msg, "Pin it", "Cancel", true)) return;
            r.S.Pin = c.Hash;
            r.Refresh();
            Save();
            RefreshChrome();
            ShowInfo("Certificate pinned. Reconnect to apply");
        }
        catch (Exception ex) { ShowInfo(ex.Message, true); }
    }
}
