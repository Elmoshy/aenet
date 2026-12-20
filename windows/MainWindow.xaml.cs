using System.Collections.ObjectModel;
using System.Diagnostics;
using System.IO;
using System.Net.Http;
using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Input;
using System.Windows.Interop;
using System.Windows.Media;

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

    /// True when the window is wide enough for the two column layout. Every layout switch hangs off this.
    public static readonly DependencyProperty WideProperty =
        DependencyProperty.Register(nameof(Wide), typeof(bool), typeof(MainWindow), new PropertyMetadata(false));

    public bool Wide
    {
        get => (bool)GetValue(WideProperty);
        set => SetValue(WideProperty, value);
    }

    const double WideFrom = 1000;

    static Brush B(string hex) => (Brush)new BrushConverter().ConvertFromString(hex);

    public MainWindow()
    {
        InitializeComponent();
        SizeChanged += (_, _) => ApplyLayout();
        Lb.Loaded += (_, _) => { HookScroll(); UpdateFade(); };
        rows.CollectionChanged += (_, __) => RefreshCount();
        Lb.ItemsSource = rows;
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

        if (Lb.SelectedIndex >= 0)
            Store.SaveSelected(Lb.SelectedIndex);

        guard.Changed += (st, d, e) => Dispatcher.Invoke(() => Apply(st, d, e));
        guard.Pinned += sv => Dispatcher.Invoke(() =>
        {
            foreach (var r in rows.Where(x => ReferenceEquals(x.S, sv)).ToList()) r.Refresh();
            Save();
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
                tray.Balloon("Ãƒâ€ NET", on ? "Still connected. It runs in the tray. Right click the icon to exit." : "Ãƒâ€ NET runs in the tray. Right click the icon to exit.");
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
            guard.Stop();
            tray.Dispose();
        };
        Apply("Disconnected", rows.Count == 0 ? "No server yet. Copy a link then press +" : "", "");
        RefreshCount();
        ApplyLayout();
        Loaded += async (_, _) =>
        {
            await Task.Delay(1800);
            await CheckForUpdatesAsync(false);
        };
    }

    void Apply(string state, string detail, string error)
    {
        on = state is "Connected" or "Connecting" or "Retrying" or "Switching";
        if (HeroPower != null) HeroPower.Content = on ? "Disconnect" : "Connect";
        Status.Text = state == "Switching" ? "Switching server" : state;
        tray.SetStatus(Status.Text);
        SubText.Text = detail;
        ErrText.Text = error;
        ErrText.Visibility = error.Length > 0 ? Visibility.Visible : Visibility.Collapsed;
        var color = state == "Connected" ? "#2ECC71" : state == "Disconnected" ? "#8A8A8A" : "#FFB300";
        Status.Foreground = B(color);
        PowerIcon.Foreground = B(state == "Disconnected" ? "#8A8A8A" : color);
        Power.BorderBrush = B(state == "Disconnected" ? "#262626" : color);
    }

    // wide layout only above the breakpoint; below it the window looks exactly as it always has
    void ApplyLayout()
    {
        bool wide = ActualWidth >= WideFrom;
        if (wide == Wide) return;
        Wide = wide;
        SmallHead.Visibility = wide ? Visibility.Collapsed : Visibility.Visible;
        Hero.Visibility = wide ? Visibility.Visible : Visibility.Collapsed;
        ListHead.Visibility = wide ? Visibility.Visible : Visibility.Collapsed;
        Fab.Visibility = wide ? Visibility.Collapsed : Visibility.Visible;
        UpdateFade();
    }

    void RefreshCount()
    {
        if (NodeCount != null) NodeCount.Text = rows.Count.ToString();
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
            var msg = on ? "The connection will stop." : "Ãƒâ€ NET will close.";
            if (Dlg.Confirm(this, "Exit Ãƒâ€ NET", msg, "Yes", "No")) { exiting = true; Close(); }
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
    }

    void Power_Up(object s, MouseButtonEventArgs e)
    {
        if (on) { guard.Stop(); return; }
        if (Lb.SelectedIndex < 0) { Apply("Disconnected", "Add a server first", ""); return; }
        Store.SaveSelected(Lb.SelectedIndex);
        guard.Start(rows.Select(r => r.S).ToList(), Lb.SelectedIndex);
    }

    void Save() => Store.Save(rows.Select(r => r.S));

    void SortRowsPreservingSelection(Row selected = null)
    {
        selected ??= Lb.SelectedItem as Row;
        var ordered = rows.OrderByDescending(r => r.S.Favorite).ToList();

        for (int i = 0; i < ordered.Count; i++)
        {
            int current = rows.IndexOf(ordered[i]);
            if (current != i) rows.Move(current, i);
        }

        if (selected != null && rows.Contains(selected))
            Lb.SelectedItem = selected;

        if (Lb.SelectedIndex >= 0)
            Store.SaveSelected(Lb.SelectedIndex);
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
    }

    int AddServers(IEnumerable<Server> list)
    {
        int n = 0;
        foreach (var s in list)
            if (!rows.Any(r => r.S.SameAs(s))) { rows.Add(new Row(s)); n++; }

        SortRowsPreservingSelection();
        Save();

        if (Lb.SelectedIndex < 0 && rows.Count > 0)
            Lb.SelectedIndex = 0;

        if (Lb.SelectedIndex >= 0)
            Store.SaveSelected(Lb.SelectedIndex);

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
            ShowInfo(bad.Count > 0 ? bad[0] : "Copy a vless / vmess / trojan / ss link first then press Add", true);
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

    async Task<bool> SubscribeAsync(string url)
    {
        try
        {
            if (!url.StartsWith("http://") && !url.StartsWith("https://")) throw new FormatException("not an http link");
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
            var selectedServer = (Lb.SelectedItem as Row)?.S;
            var old = rows.Where(r => r.S.Sub == url).Select(r => r.S).ToList();
            bool selectedWasInSubscription = selectedServer != null &&
                old.Any(x => ReferenceEquals(x, selectedServer));

            foreach (var r in rows.Where(r => r.S.Sub == url).ToList())
                rows.Remove(r);
            foreach (var sv in ok)
            {
                sv.Sub = url;
                var o = old.FirstOrDefault(x => x.SameAs(sv));      // keep the pins and fragment choice of servers that stay
                if (o != null)
                {
                    if (sv.Pin.Length == 0) sv.Pin = o.Pin;
                    sv.Fragment |= o.Fragment;
                    sv.Favorite = o.Favorite;
                }
            }
            AddServers(ok);

            if (selectedWasInSubscription)
            {
                var replacement = rows.FirstOrDefault(r => r.S.SameAs(selectedServer));
                if (replacement != null)
                {
                    Lb.SelectedItem = replacement;
                    Store.SaveSelected(Lb.SelectedIndex);
                }
            }

            ShowInfo($"Subscription: {ok.Count} server(s)");
            return true;
        }
        catch (Exception ex) { ShowInfo(ex.Message, true); return false; }
    }

    async void Sub_Click(object s, RoutedEventArgs e)
    {
        var url = Dlg.Ask(this, "Add subscription", "Paste the subscription link", "Add");
        if (!string.IsNullOrWhiteSpace(url)) await SubscribeAsync(url);
    }

    async void UpdateSubs_Click(object s, RoutedEventArgs e)
    {
        var urls = rows.Select(r => r.S.Sub).Where(u => u.Length > 0).Distinct().ToList();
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

    void Fab_Up(object s, MouseButtonEventArgs e) => ShowAddMenu(Fab, PlacementMode.Top);

    void AddWide_Click(object s, RoutedEventArgs e) => ShowAddMenu(AddWide, PlacementMode.Bottom);

    void ShowAddMenu(FrameworkElement anchor, PlacementMode mode) => ShowMenu(anchor, mode,
        ("Paste from clipboard", Paste), ("Type a link", TypeLink), ("Import file", ImportFile), ("New empty server", () => New_Click(null, null)));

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
        Dlg.Info(this, "About Ãƒâ€ NET", $"Version {v.Major}.{v.Minor}.{v.Build}\n\nVLESS, VMess, Trojan and Shadowsocks over the Xray core.");
    }

    // ---------------------------------------------------------------- delete
    void DeleteRow(Row r)
    {
        if (!Dlg.Confirm(this, "Delete server", $"Delete \"{r.S.Name}\"?", "Delete", "Cancel", true)) return;
        int i = rows.IndexOf(r);
        rows.Remove(r);
        Save();
        Lb.SelectedIndex = rows.Count == 0 ? -1 : Math.Min(Math.Max(i, 0), rows.Count - 1);
        Store.SaveSelected(Lb.SelectedIndex);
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
        Lb.SelectedIndex = -1;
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
    async Task PingRow(Row r)
    {
        r.Ping = "...";
        int ms = await Engine.RealDelayAsync(r.S);
        if (ms == -2) ms = await Engine.TcpPingAsync(r.S.Address, r.S.Port);
        r.Ping = ms < 0 ? "fail" : $"{ms} ms";
        r.Refresh();
        Save();
    }

    async void PingAll_Click(object s, RoutedEventArgs e) =>
        await Task.WhenAll(rows.ToList().Select(PingRow));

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
        Lb.SelectedIndex = i;
        Store.SaveSelected(i);
        Save();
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
            ShowInfo("Certificate pinned. Reconnect to apply");
        }
        catch (Exception ex) { ShowInfo(ex.Message, true); }
    }
}
