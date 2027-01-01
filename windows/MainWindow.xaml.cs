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
using System.Windows.Media.Animation;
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

    static Brush B(string hex) => (Brush)new BrushConverter().ConvertFromString(hex);

    public MainWindow()
    {
        InitializeComponent();
        ApplyLanguage();
        Loc.I.Changed += ApplyLanguage;
        Loaded += (_, _) => FitPhoneClient();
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

        // stored order is the display order, exactly like Android: a favorite is a marker and a
        // filter, never a re-grouping of the list on startup
        foreach (var s in loaded)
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
        Apply("Disconnected", rows.Count == 0 ? Loc.I["no_server_selected_add"] : "", "");
        RefreshChrome();
        PaintFilter();
        ShowView("servers");
        Loaded += async (_, _) =>
        {
            subTimer.Start();
            // opening check: refresh now if the chosen period already passed
            // (or never ran); quiet, and it never blocks the window
            await CheckSubscriptionAutoUpdateAsync();
            await Task.Delay(1800);
            await CheckForUpdatesAsync(false);
            // the proxy guard is installed in the background at startup: paint its real state once
            ProxyWatchdog.Installed();
            RefreshSettings();
        };
    }

    void Apply(string state, string detail, string error)
    {
        lastState = state;
        on = state is "Connected" or "Connecting" or "Retrying" or "Switching";
        Status.Text = state switch
        {
            "Connected" => Loc.I["status_connected"],
            "Connecting" => Loc.I["status_connecting"],
            "Disconnected" => Loc.I["status_disconnected"],
            "Switching" => Loc.I["status_switching"],
            _ => state
        };
        tray.SetStatus(Status.Text);
        if (state == "Disconnected")
            SubText.Text = detail.Length > 0 ? detail
                : Lb.SelectedItem is Row sel ? Loc.F("selected_server_label", sel.Title)
                : rows.Count == 0 ? Loc.I["no_server_selected_add"]
                : Loc.I["choose_server"];
        else if (detail.Length > 0) SubText.Text = FormatVia(detail);
        ErrText.Text = error;
        ErrText.Visibility = error.Length > 0 ? Visibility.Visible : Visibility.Collapsed;

        // Android identity: the power circle carries the state (solid green connected,
        // white ring on the raised card while connecting, plain dark ring disconnected),
        // the status word is white when it is live and grey when it is not
        bool connected = state == "Connected";
        bool working = on && !connected;
        var color = connected ? "#FFFFFF" : state == "Disconnected" ? "#8A8A8A" : "#FFB300";
        Status.Foreground = B(color);
        PowerIcon.Fill = B(connected ? "#000000" : working ? "#FFFFFF" : "#8A8A8A");
        Power.Background = B(connected ? "#2ECC71" : working ? "#161616" : "#0B0B0B");
        Power.BorderBrush = B(connected ? "#2ECC71" : working ? "#FFFFFF" : "#262626");
        Power.ToolTip = Loc.I[on ? "disconnect" : "connect"];
        if (working) StartRing(); else StopRing();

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
        // Android shows the download/upload and ping/duration tiles only while connected
        MetricsRail.Visibility = connected ? Visibility.Visible : Visibility.Collapsed;
        liveName = state == "Connected" && detail.Length > 0
            ? detail.Split(new[] { " (compat TLS " }, StringSplitOptions.None)[0]
            : null;
        UpdateDuration();
        RefreshCert();
        RefreshLive();
    }

    RotateTransform ringSpin;

    void StartRing()
    {
        if (PowerRing.Visibility == Visibility.Visible) return;
        ringSpin ??= new RotateTransform();
        PowerRing.RenderTransformOrigin = new Point(0.5, 0.5);
        PowerRing.RenderTransform = ringSpin;
        ringSpin.BeginAnimation(RotateTransform.AngleProperty,
            new DoubleAnimation(0, 360, TimeSpan.FromMilliseconds(900)) { RepeatBehavior = RepeatBehavior.Forever });
        PowerRing.Visibility = Visibility.Visible;
    }

    void StopRing()
    {
        if (PowerRing.Visibility != Visibility.Visible) return;
        ringSpin?.BeginAnimation(RotateTransform.AngleProperty, null);
        PowerRing.Visibility = Visibility.Collapsed;
    }

    string liveName;

    /// the green dot on the card of the server the tunnel runs through
    void RefreshLive()
    {
        foreach (var r in rows) r.IsLive = liveName != null && r.S.Name == liveName;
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
            return text;
        }
        var via = row.Title;
        int compat = detail.IndexOf(" (compat TLS ", StringComparison.Ordinal);
        if (compat >= 0) via += detail.Substring(compat);
        return via;
    }

    void UpdateDuration()
    {
        var text = connectedSince is DateTime since
            ? $"{(int)(DateTime.Now - since).TotalMinutes:00}:{(DateTime.Now - since).Seconds:00}"
            : "\u2014";
        DurationText.Text = text;
        if (connectedSince is DateTime)
        {
            Traffic.Sample(out var down, out var up);
            DownText.Text = down;
            UpText.Text = up;
        }
        else
        {
            Traffic.Reset();
            DownText.Text = "0 B/s";
            UpText.Text = "0 B/s";
        }
        var sel = Lb?.SelectedItem as Row;
        PingMetricText.Text = sel?.Ping ?? "- ms";
        PingMetricText.Foreground = sel?.PingBrush ?? B("#8A8A8A");
    }

    void ShowView(string view)
    {
        currentView = view;
        ServersPage.Visibility = view == "servers" ? Visibility.Visible : Visibility.Collapsed;
        SubsPage.Visibility = view == "subs" ? Visibility.Visible : Visibility.Collapsed;
        DiagPage.Visibility = view == "diag" ? Visibility.Visible : Visibility.Collapsed;
        SettingsPage.Visibility = view == "settings" ? Visibility.Visible : Visibility.Collapsed;
        Title = "\u00C6NET \u2014 " + Loc.I[view == "servers" ? "servers" : view == "subs" ? "subscriptions"
            : view == "diag" ? "diagnostics" : "settings"];
        // the drawer marks the open section with the raised card colour, like the Android navigation view
        foreach (var (btn, key) in new[]
        {
            (DrawerHome, "servers"), (DrawerSubs, "subs"), (DrawerDiag, "diag"), (DrawerSettings, "settings")
        })
        {
            bool active = key == view;
            btn.Background = B(active ? "#161616" : "#00000000");
            btn.Foreground = B("#FFFFFF");
        }
        if (view == "subs") RebuildSubs();
        RefreshChrome();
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
        SubUpdateAllBtn.Visibility = SubUrls().Count > 0 ? Visibility.Visible : Visibility.Collapsed;

        int visible = rows.Count(r => !favoritesOnly || r.S.Favorite);
        EmptyBox.Visibility = visible == 0 ? Visibility.Visible : Visibility.Collapsed;
        EmptyText.Text = Loc.I[rows.Count == 0 ? "empty_server_list" : "empty_favorites_list"];

        RefreshCert();
        RefreshSettings();
        RefreshSubSettings();
        var sel = Lb.SelectedItem as Row;
        DiagServerText.Text = sel == null
            ? Loc.I["diag_no_server"]
            : Loc.F("diag_target", sel.Title, sel.S.Address, sel.S.Port);
        if (SubsPage.Visibility == Visibility.Visible) RebuildSubs();
        UpdateDuration();
    }

    void RefreshCert()
    {
        if (DiagCertChip == null) return;
        var sel = Lb?.SelectedItem as Row;
        DiagCertChip.Visibility = sel == null ? Visibility.Collapsed : Visibility.Visible;
        if (sel == null) return;
        DiagCertDot.Fill = sel.CertDotBrush;
        DiagCertText.Text = sel.CertShort;
        DiagCertText.Foreground = sel.CertBrush;
        DiagCertChip.ToolTip = sel.CertTooltip;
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
        if (SetProxyText == null) return;
        // what Windows is doing right now, and whether the guard that covers a hard kill is in place
        bool proxyOn = SystemProxy.IsOn(Engine.Http);
        bool answering = proxyOn && SystemProxy.Listening(Engine.Http, 150);
        SetProxyText.Text = Loc.I[proxyOn ? (answering ? "proxy_on" : "proxy_on_dead") : "proxy_off"];
        SetProxyText.Foreground = B(proxyOn ? (answering ? "#2ECC71" : "#FFB300") : "#8A8A8A");
        SetProxyGuardText.Text = Loc.I[ProxyWatchdog.InstalledCached ? "proxy_guard_on" : "proxy_guard_off"];
    }

    void SetAutoPin_Click(object s, RoutedEventArgs e)
    {
        if (Lb.SelectedItem is not Row r) return;
        r.S.AutoPin = SetAutoPin.IsChecked == true;
        Save();
        ShowInfo(Loc.I["saved_reconnect"]);
    }

    void SetFragment_Click(object s, RoutedEventArgs e)
    {
        if (Lb.SelectedItem is not Row r) return;
        r.S.Fragment = SetFragment.IsChecked == true;
        r.Refresh();
        Save();
        ShowInfo(Loc.I["saved_reconnect"]);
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
        var culture = Loc.IsRtl ? System.Globalization.CultureInfo.GetCultureInfo("ar-EG") : System.Globalization.CultureInfo.CurrentCulture;
        return local.Date == DateTime.Today
            ? Loc.F("time_today", local.ToString("HH:mm", culture))
            : local.Date == DateTime.Today.AddDays(1)
                ? Loc.F("time_tomorrow", local.ToString("HH:mm", culture))
                : local.ToString("d MMM HH:mm", culture);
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
        string last = successes.Count == 0 ? Loc.I["never"] : FormatWhen(successes.Max());
        string detail;
        if (urls.Count == 0)
            detail = Loc.I["no_subscriptions"];
        else if (hours == 0)
            detail = Loc.F("subs_off", last);
        else
        {
            var next = urls
                .Select(u => SubscriptionAutoUpdate.NextDueUtc(SubRecord(u), now, hours))
                .Where(t => t != null).Select(t => t.Value).Min();
            detail = Loc.F("subs_next", last, next <= now ? Loc.I["due_now"] : FormatWhen(next));
        }
        SubStatusText.Text = detail;
        SubAutoText.Text = detail;
        SubAutoBtn.Content = Loc.F("auto_update_prefix",
            SubscriptionAutoUpdate.DescribeInterval(hours).ToLowerInvariant());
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
        SubsEmpty.Text = Loc.I["no_subscriptions_yet"];
        foreach (var url in urls)
        {
            int count = rows.Count(r => r.S.Sub == url);
            string host = Uri.TryCreate(url, UriKind.Absolute, out var uri) ? uri.Host : Loc.I["subscriptions"];
            var grid = new Grid();
            grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
            grid.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
            var texts = new StackPanel();
            texts.Children.Add(new TextBlock
            {
                Text = host, Foreground = Brushes.White, FontSize = 15.5, FontWeight = FontWeights.Bold,
                FontFamily = Loc.DisplayFont, TextTrimming = TextTrimming.CharacterEllipsis
            });
            var updated = SubRecord(url)?.LastSuccessUtc;
            texts.Children.Add(new TextBlock
            {
                Text = Loc.F("servers_count", count) +
                       (updated == null ? " \u00B7 " + Loc.I["not_updated_yet"] : " \u00B7 " + Loc.F("summary_last_updated", FormatWhen(updated.Value))),
                Foreground = B("#8A8A8A"), FontSize = 12.5, Margin = new Thickness(0, 6, 0, 0),
                FontFamily = Loc.BodyFont, TextWrapping = TextWrapping.Wrap
            });
            grid.Children.Add(texts);
            var update = new Button
            {
                Content = Loc.I["update_now"],
                Tag = url,
                Style = (Style)FindResource("PillGhost"),
                Height = 38,
                FontSize = 13.5,
                FontFamily = Loc.DisplayFont,
                VerticalAlignment = VerticalAlignment.Center
            };
            update.Click += SubUpdate_Click;
            Grid.SetColumn(update, 1);
            grid.Children.Add(update);
            SubsList.Children.Add(new Border
            {
                Background = B("#0B0B0B"), BorderBrush = B("#262626"), BorderThickness = new Thickness(1.5),
                CornerRadius = new CornerRadius(16), Padding = new Thickness(16), Margin = new Thickness(0, 0, 0, 10),
                Child = grid
            });
        }
    }

    async void SubUpdate_Click(object s, RoutedEventArgs e)
    {
        if (s is Button btn && btn.Tag is string url)
        {
            btn.IsEnabled = false;
            btn.Content = Loc.I["updating"];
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
        SetDiagStep(DiagDnsDot, DiagDnsIcon, DiagDnsText, "idle", Loc.I["waiting"]);
        SetDiagStep(DiagTcpDot, DiagTcpIcon, DiagTcpText, "idle", Loc.I["waiting"]);
        SetDiagStep(DiagTlsDot, DiagTlsIcon, DiagTlsText, "idle", Loc.I["waiting"]);
        SetDiagStep(DiagProxyDot, DiagProxyIcon, DiagProxyText, "idle", Loc.I["waiting"]);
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
            DiagVerdictShow(Loc.I["verdict_no_server_title"], Loc.I["verdict_no_server_body"],
                "#FFB300", "#4D3A00", "#1A1405");
            return;
        }
        diagRunning = true;
        DiagRun.IsEnabled = false;
        DiagRun.Content = Loc.I["checking"];
        DiagVerdict.Visibility = Visibility.Collapsed;
        try
        {
            var srv = r.S;
            SetDiagStep(DiagDnsDot, DiagDnsIcon, DiagDnsText, "run", Loc.I["checking"]);
            if (IPAddress.TryParse(srv.Address, out _))
                SetDiagStep(DiagDnsDot, DiagDnsIcon, DiagDnsText, "ok", Loc.I["dns_ip"]);
            else
            {
                try
                {
                    var lookup = Dns.GetHostAddressesAsync(srv.Address);
                    if (await Task.WhenAny(lookup, Task.Delay(5000)) != lookup)
                        SetDiagStep(DiagDnsDot, DiagDnsIcon, DiagDnsText, "err", Loc.I["dns_timeout"]);
                    else
                    {
                        var addrs = await lookup;
                        SetDiagStep(DiagDnsDot, DiagDnsIcon, DiagDnsText,
                            addrs.Length > 0 ? "ok" : "err",
                            addrs.Length > 0 ? Loc.F("dns_ok", srv.Address, addrs[0]) : Loc.I["dns_empty"]);
                    }
                }
                catch (Exception ex)
                {
                    SetDiagStep(DiagDnsDot, DiagDnsIcon, DiagDnsText, "err", Loc.F("dns_fail", ex.Message));
                }
            }

            SetDiagStep(DiagTcpDot, DiagTcpIcon, DiagTcpText, "run", Loc.I["checking"]);
            int tcp = await Engine.TcpPingAsync(srv.Address, srv.Port);
            if (tcp < 0)
            {
                SetDiagStep(DiagTcpDot, DiagTcpIcon, DiagTcpText, "err", Loc.I["tcp_fail"]);
                SetDiagStep(DiagTlsDot, DiagTlsIcon, DiagTlsText, "err", Loc.I["not_checked_unreachable"]);
                SetDiagStep(DiagProxyDot, DiagProxyIcon, DiagProxyText, "err", Loc.I["not_checked_unreachable"]);
                DiagVerdictShow(Loc.I["verdict_unreachable_title"], Loc.I["verdict_unreachable_body"],
                    "#FF5252", "#5C1F1F", "#1A0707");
                return;
            }
            SetDiagStep(DiagTcpDot, DiagTcpIcon, DiagTcpText, "ok", Loc.F("tcp_ok", tcp));

            SetDiagStep(DiagTlsDot, DiagTlsIcon, DiagTlsText, "run", Loc.I["checking"]);
            bool certWarn = false;
            if (srv.Security == "reality")
                SetDiagStep(DiagTlsDot, DiagTlsIcon, DiagTlsText, "ok", Loc.I["tls_reality"]);
            else if (srv.Security != "tls")
                SetDiagStep(DiagTlsDot, DiagTlsIcon, DiagTlsText, "ok", Loc.I["tls_none"]);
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
                            Loc.F("tls_pinned_ok", cert.NotAfter.ToString("yyyy-MM-dd")));
                    else if (pins.Length > 0)
                    {
                        certWarn = true;
                        SetDiagStep(DiagTlsDot, DiagTlsIcon, DiagTlsText, "warn",
                            Loc.I["tls_pin_diff"]);
                    }
                    else if (cert.Bad)
                    {
                        certWarn = true;
                        SetDiagStep(DiagTlsDot, DiagTlsIcon, DiagTlsText, "warn",
                            Loc.I["tls_unverified"]);
                    }
                    else
                        SetDiagStep(DiagTlsDot, DiagTlsIcon, DiagTlsText, "ok",
                            Loc.F("tls_ok", cert.NotAfter.ToString("yyyy-MM-dd")));
                }
                catch (Exception ex)
                {
                    certWarn = true;
                    SetDiagStep(DiagTlsDot, DiagTlsIcon, DiagTlsText, "warn",
                        Loc.F("tls_fail", ex.Message));
                }
            }

            bool proxyChecked = on;
            bool proxyOk = false;
            if (!on)
                SetDiagStep(DiagProxyDot, DiagProxyIcon, DiagProxyText, "idle",
                    Loc.I["tunnel_connect_first"]);
            else
            {
                SetDiagStep(DiagProxyDot, DiagProxyIcon, DiagProxyText, "run", Loc.I["checking"]);
                proxyOk = await Engine.HealthAsync();
                SetDiagStep(DiagProxyDot, DiagProxyIcon, DiagProxyText, proxyOk ? "ok" : "err",
                    Loc.I[proxyOk ? "tunnel_ok" : "tunnel_fail"]);
            }

            if (proxyChecked && !proxyOk)
                DiagVerdictShow(Loc.I["verdict_tunnel_title"], Loc.I["verdict_tunnel_body"],
                    "#FF5252", "#5C1F1F", "#1A0707");
            else if (certWarn)
                DiagVerdictShow(Loc.I["verdict_works_unverified"], Loc.I["verdict_unverified_body"],
                    "#FFB300", "#4D3A00", "#1A1405");
            else
                DiagVerdictShow(Loc.I["verdict_all_good"],
                    Loc.I[proxyChecked ? "verdict_good_proxy" : "verdict_good_no_proxy"],
                    "#2ECC71", "#1E4D30", "#07170D");
        }
        catch (Exception ex)
        {
            DiagVerdictShow(Loc.I["verdict_failed_title"], ex.Message, "#FF5252", "#5C1F1F", "#1A0707");
        }
        finally
        {
            diagRunning = false;
            DiagRun.IsEnabled = true;
            DiagRun.Content = Loc.I["run_diagnostics"];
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
            var msg = Loc.I[on ? "exit_connected" : "exit_plain"];
            if (Dlg.Confirm(this, Loc.I["exit_title"], msg, Loc.I["yes"], Loc.I["no"])) { exiting = true; Close(); }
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
                ? Loc.I["no_server_add"]
                : Loc.I["choose_server"], "");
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

    // same order as Android: measured pings ascending, servers with no measurement yet next, failed ones
    // last, and a favorite only breaks ties. Starring a server therefore never lifts it above a faster
    // one, and the favorites filter stays a filter instead of a re-grouping of the list.
    static int SortTier(Row r) => r.PingMs is int ms && ms > 0 ? 0 : r.Ping == "fail" ? 2 : 1;

    /// after a ping, an add, a favorite toggle and at startup the list is ordered by that rule; selection
    /// is restored by object, never swapped for the fastest server, and the live connection is not touched
    void SortRowsPreservingSelection(Row selected = null) =>
        ReorderRows(rows
            .OrderBy(SortTier)
            .ThenBy(r => r.PingMs ?? int.MaxValue)
            .ThenByDescending(r => r.S.Favorite)
            .ToList(), selected);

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
        if (string.IsNullOrWhiteSpace(t)) { ShowInfo(Loc.I["clipboard_empty"], true); return; }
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
            ShowInfo(bad.Count > 0 ? bad[0] : Loc.I["import_bad_link"], true);
            return;
        }
        ShowInfo(Loc.F("import_added_count", AddServers(ok)));
    }

    async void TypeLink()
    {
        var t = Dlg.Ask(this, Loc.I["add_link_title"], Loc.I["add_link_desc"], Loc.I["add"]);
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
            if (!quiet) ShowInfo(Loc.I["subscription_running"]);
            return false;
        }
        subBusy = true;
        try
        {
            if (!url.StartsWith("http://") && !url.StartsWith("https://")) throw new FormatException(Loc.I["sub_invalid"]);
            var record = SubRecord(url, create: true);
            record.LastAttemptUtc = DateTime.UtcNow;
            SaveSubSettings(url);
            using var http = new HttpClient { Timeout = TimeSpan.FromSeconds(15) };
            http.DefaultRequestHeaders.UserAgent.ParseAdd("AENET/1.0");
            using var response = await http.GetAsync(url, HttpCompletionOption.ResponseHeadersRead);
            response.EnsureSuccessStatusCode();
            if (response.Content.Headers.ContentLength is long length && length > 2_000_000)
                throw new FormatException(Loc.I["sub_too_large"]);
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
                if (total > 2_000_000) throw new FormatException(Loc.I["sub_too_large"]);
                body.Append(buffer, 0, read);
            }
            var text = body.ToString();
            var (ok, _) = LinkParser.ParseAll(LinkParser.DecodeSubscription(text));
            if (ok.Count == 0) throw new FormatException(Loc.I["sub_empty"]);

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
            if (!quiet) ShowInfo(Loc.F("subscription_added", ok.Count));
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
        var url = Dlg.Ask(this, Loc.I["add_subscription_title"], Loc.I["add_subscription_desc"], Loc.I["add"]);
        if (!string.IsNullOrWhiteSpace(url)) await SubscribeAsync(url);
    }

    async void UpdateSubs_Click(object s, RoutedEventArgs e)
    {
        var urls = SubUrls();
        if (urls.Count == 0) { ShowInfo(Loc.I["no_subscriptions"]); return; }
        ShowInfo(Loc.I["updating"]);
        int ok = 0;
        foreach (var u in urls) if (await SubscribeAsync(u)) ok++;
        if (ok == urls.Count) ShowInfo(Loc.F("updated_subs", ok));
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
        (Loc.I["paste_clipboard"], Paste), (Loc.I["type_link"], TypeLink), (Loc.I["import_file"], ImportFile),
        (Loc.I["new_empty_server"], () => New_Click(null, null)), (Loc.I["add_subscription"], () => Sub_Click(null, null)));

    void More_Click(object s, RoutedEventArgs e) => OpenDrawer();

    /// the wordmark is the way home from any section, like the back arrow on the phone
    void Home_Click(object s, RoutedEventArgs e)
    {
        CloseDrawer();
        ShowView("servers");
    }

    // ---------------------------------------------------------------- drawer
    void OpenDrawer()
    {
        Scrim.Visibility = Visibility.Visible;
        DrawerPanel.Visibility = Visibility.Visible;
        DrawerShift.BeginAnimation(TranslateTransform.XProperty,
            new DoubleAnimation(DrawerShift.X, 0, TimeSpan.FromMilliseconds(200))
            { EasingFunction = new CubicEase { EasingMode = EasingMode.EaseOut } });
        Scrim.BeginAnimation(OpacityProperty, new DoubleAnimation(0, 1, TimeSpan.FromMilliseconds(200)));
    }

    void CloseDrawer()
    {
        if (DrawerPanel.Visibility != Visibility.Visible) return;
        var slide = new DoubleAnimation(0, 304, TimeSpan.FromMilliseconds(160))
        { EasingFunction = new CubicEase { EasingMode = EasingMode.EaseIn } };
        slide.Completed += (_, __) =>
        {
            DrawerPanel.Visibility = Visibility.Collapsed;
            Scrim.Visibility = Visibility.Collapsed;
        };
        DrawerShift.BeginAnimation(TranslateTransform.XProperty, slide);
        Scrim.BeginAnimation(OpacityProperty, new DoubleAnimation(1, 0, TimeSpan.FromMilliseconds(160)));
    }

    void Scrim_Click(object s, MouseButtonEventArgs e) => CloseDrawer();

    void Drawer_Click(object s, RoutedEventArgs e)
    {
        CloseDrawer();
        if (s is FrameworkElement el && el.Tag is string view) ShowView(view);
    }

    void DrawerLog_Click(object s, RoutedEventArgs e) { CloseDrawer(); ShowLog(); }
    void DrawerAbout_Click(object s, RoutedEventArgs e) { CloseDrawer(); ShowAbout(); }
    void DrawerUpdates_Click(object s, RoutedEventArgs e) { CloseDrawer(); CheckUpdates_Click(); }

    // ---------------------------------------------------------------- language and phone size
    bool applyingLanguage;
    bool fitted;

    /// Arabic and English from the same window: the font pair, the reading direction and every
    /// string the code owns are re-applied here, the bound ones follow the table on their own.
    void ApplyLanguage()
    {
        var body = Loc.BodyFont;
        FontFamily = body;
        Resources["BodyFont"] = body;
        Resources["DisplayFont"] = Loc.DisplayFont;
        Root.FlowDirection = Loc.IsRtl ? FlowDirection.RightToLeft : FlowDirection.LeftToRight;
        DrawerPanel.FlowDirection = Root.FlowDirection;
        // the panel is placed physically on the right in both languages; only its contents mirror
        DrawerPanel.HorizontalAlignment = HorizontalAlignment.Right;
        DrawerShift.X = 304;
        if (DrawerContent != null) DrawerContent.FlowDirection = Root.FlowDirection;
        if (LangCombo != null)
        {
            applyingLanguage = true;
            try
            {
                foreach (ComboBoxItem item in LangCombo.Items)
                    if ((item.Tag as string) == Loc.I.Choice) LangCombo.SelectedItem = item;
            }
            finally { applyingLanguage = false; }
        }
        if (Lb?.ItemsSource == null) return;
        Apply(lastState, "", "");
        RefreshChrome();
    }

    // ---------------------------------------------------------------- preview renderer
    /// a few measured pings so the card states show up in the rendered screens
    internal void ShotPings()
    {
        var values = new[] { "48 ms", "96 ms", "fail" };
        for (int i = 0; i < rows.Count && i < values.Length; i++) rows[i].Ping = values[i];
        RefreshChrome();
    }

    internal void ShotView(string view) => ShowView(view);

    internal void ShotDrawer()
    {
        Scrim.Visibility = Visibility.Visible;
        Scrim.Opacity = 1;
        DrawerPanel.Visibility = Visibility.Visible;
        DrawerShift.BeginAnimation(TranslateTransform.XProperty, null);
        DrawerShift.X = 0;
    }

    void Lang_Changed(object s, SelectionChangedEventArgs e)
    {
        if (applyingLanguage) return;
        if (LangCombo.SelectedItem is ComboBoxItem item && item.Tag is string choice) Loc.I.SetChoice(choice);
    }

    /// a fixed canvas, a little wider than the phone and a third shorter, so two cards fit side by side
    const double CanvasWidth = 549;
    const double CanvasHeight = 595;

    void FitPhoneClient()
    {
        if (fitted) return;
        fitted = true;
        var chromeW = Width - ActualWidth;
        var chromeH = Height - ActualHeight;
        Width = CanvasWidth + (chromeW > 0 ? chromeW : 0);
        Height = CanvasHeight + (chromeH > 0 ? chromeH : 0);
    }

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
                if (manual) Dlg.Info(this, Loc.I["up_to_date"], Loc.F("you_use_version", current));
                return;
            }

            var notes = string.IsNullOrWhiteSpace(release.Notes) ? Loc.I["update_notes_missing"] : release.Notes.Trim();
            if (notes.Length > 1200) notes = notes.Substring(0, 1200) + "…";
            var prompt = Loc.F("update_prompt", release.Version, current, notes);
            if (!Dlg.Confirm(this, Loc.I["update_available"], prompt, Loc.I["download_action"], Loc.I["later"])) return;
            userAcceptedUpdate = true;

            var installer = await UpdateManager.DownloadAndVerifyAsync(release, () => on);
            if (!Dlg.Confirm(this, Loc.I["update_verified_title"], Loc.F("update_verified_body", release.InstallerName), Loc.I["install_action"], Loc.I["later"]))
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
            if (manual || userAcceptedUpdate) Dlg.Info(this, Loc.I["update_failed_title"], ex.Message);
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
        Dlg.Text(this, Loc.I["log_title"], text.Length == 0 ? Loc.I["empty_log"] : text);
    }

    void ShowAbout()
    {
        var v = System.Reflection.Assembly.GetExecutingAssembly().GetName().Version;
        Dlg.Info(this, Loc.I["about_title"], Loc.F("about_version", $"{v.Major}.{v.Minor}.{v.Build}"));
    }

    // ---------------------------------------------------------------- delete
    void DeleteRow(Row r)
    {
        if (!Dlg.Confirm(this, Loc.I["delete_server_title"], Loc.F("confirm_delete", r.S.Name), Loc.I["delete"], Loc.I["cancel"], true)) return;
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
        if (!Dlg.Confirm(this, Loc.I["delete_all_title"], Loc.I["delete_all_ask"], Loc.I["delete_all_servers"], Loc.I["cancel"], true)) return;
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
        SortRowsPreservingSelection();
        Save();
        RefreshChrome();
    }

    // sort only after every measurement finished, never midway through the batch;
    // Save() then persists the new list order (and the selected index was already
    // re-saved by the reorder), favorites and server data ride along unchanged
    async void PingAll_Click(object s, RoutedEventArgs e)
    {
        await Task.WhenAll(rows.ToList().Select(MeasurePing));
        SortRowsPreservingSelection();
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
        ShowInfo(Loc.I["saved_reconnect"]);
    }

    void Edit_Click(object s, RoutedEventArgs e)
    {
        if (Lb.SelectedItem is Row r) Edit(r);
    }

    void New_Click(object s, RoutedEventArgs e)
    {
        var n = ServerEditor.Show(this, null);
        if (n == null) return;
        ShowInfo(Loc.I[AddServers(new[] { n }) > 0 ? "server_added" : "server_exists"]);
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
            var msg = Loc.F("pin_body", c.Subject, c.Issuer, c.NotAfter.ToString("yyyy-MM-dd"));
            if (!Dlg.Confirm(this, Loc.I["pin_title"], msg, Loc.I["pin_action"], Loc.I["cancel"], true)) return;
            r.S.Pin = c.Hash;
            r.Refresh();
            Save();
            RefreshChrome();
            ShowInfo(Loc.I["certificate_pinned"]);
        }
        catch (Exception ex) { ShowInfo(ex.Message, true); }
    }
}
