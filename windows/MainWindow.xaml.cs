using System.Collections.ObjectModel;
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
    bool on;

    static Brush B(string hex) => (Brush)new BrushConverter().ConvertFromString(hex);

    public MainWindow()
    {
        InitializeComponent();
        Lb.ItemsSource = rows;
        foreach (var s in Store.Load()) rows.Add(new Row(s));
        Lb.SelectedIndex = rows.Count > 0 ? Math.Min(Store.LoadSelected(), rows.Count - 1) : -1;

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
        Closing += (_, _) => guard.Stop();
        Apply("Disconnected", rows.Count == 0 ? "No server yet. Copy a link then press +" : "", "");
    }

    void Apply(string state, string detail, string error)
    {
        on = state is "Connected" or "Connecting" or "Retrying" or "Switching";
        Status.Text = state == "Switching" ? "Switching server" : state;
        SubText.Text = detail;
        ErrText.Text = error;
        ErrText.Visibility = error.Length > 0 ? Visibility.Visible : Visibility.Collapsed;
        var color = state == "Connected" ? "#2ECC71" : state == "Disconnected" ? "#8A8A8A" : "#FFB300";
        Status.Foreground = B(color);
        PowerIcon.Foreground = B(state == "Disconnected" ? "#8A8A8A" : color);
        Power.BorderBrush = B(state == "Disconnected" ? "#262626" : color);
    }

    void Power_Up(object s, MouseButtonEventArgs e)
    {
        if (on) { guard.Stop(); return; }
        if (Lb.SelectedIndex < 0) { Apply("Disconnected", "Add a server first", ""); return; }
        Store.SaveSelected(Lb.SelectedIndex);
        guard.Start(rows.Select(r => r.S).ToList(), Lb.SelectedIndex);
    }

    void Save() => Store.Save(rows.Select(r => r.S));

    int AddServers(IEnumerable<Server> list)
    {
        int n = 0;
        foreach (var s in list)
            if (!rows.Any(r => r.S.SameAs(s))) { rows.Add(new Row(s)); n++; }
        Save();
        if (Lb.SelectedIndex < 0 && rows.Count > 0) Lb.SelectedIndex = 0;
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
        var t = InputBox.Ask(this, "Link (vless:// vmess:// trojan:// ss:// or a subscription)");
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
            var old = rows.Where(r => r.S.Sub == url).Select(r => r.S).ToList();
            foreach (var r in rows.Where(r => r.S.Sub == url).ToList()) rows.Remove(r);
            foreach (var sv in ok)
            {
                sv.Sub = url;
                var o = old.FirstOrDefault(x => x.SameAs(sv));      // keep the pins and fragment choice of servers that stay
                if (o != null)
                {
                    if (sv.Pin.Length == 0) sv.Pin = o.Pin;
                    sv.Fragment |= o.Fragment;
                }
            }
            AddServers(ok);
            ShowInfo($"Subscription: {ok.Count} server(s)");
            return true;
        }
        catch (Exception ex) { ShowInfo(ex.Message, true); return false; }
    }

    async void Sub_Click(object s, RoutedEventArgs e)
    {
        var url = InputBox.Ask(this, "Subscription link");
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
        var m = new ContextMenu { Background = B("#0B0B0B"), Foreground = Brushes.White, BorderBrush = B("#262626"), PlacementTarget = anchor, Placement = mode };
        foreach (var it in items)
        {
            var act = it.Do;
            var mi = new MenuItem { Header = it.Text, Foreground = Brushes.White };
            mi.Click += (_, __) => act();
            m.Items.Add(mi);
        }
        m.IsOpen = true;
    }

    void Fab_Up(object s, MouseButtonEventArgs e) => ShowMenu(Fab, PlacementMode.Top,
        ("Paste from clipboard", Paste), ("Type a link", TypeLink), ("Import file", ImportFile), ("New empty server", () => New_Click(null, null)));

    void More_Click(object s, RoutedEventArgs e) => ShowMenu((FrameworkElement)s, PlacementMode.Bottom,
        ("Add subscription", () => Sub_Click(null, null)), ("Update subscriptions", () => UpdateSubs_Click(null, null)),
        ("Core log", ShowLog), ("About", ShowAbout));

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
        MessageBox.Show(this, $"ÆNET {v.Major}.{v.Minor}.{v.Build}\n\nVLESS, VMess, Trojan and Shadowsocks over the Xray core.", "About", MessageBoxButton.OK, MessageBoxImage.Information);
    }

    // ---------------------------------------------------------------- delete
    void DeleteRow(Row r)
    {
        if (MessageBox.Show(this, $"Delete \"{r.S.Name}\"?", "Delete", MessageBoxButton.YesNo, MessageBoxImage.Question) != MessageBoxResult.Yes) return;
        int i = rows.IndexOf(r);
        rows.Remove(r);
        Save();
        Lb.SelectedIndex = rows.Count == 0 ? -1 : Math.Min(Math.Max(i, 0), rows.Count - 1);
    }

    void Delete_Click(object s, RoutedEventArgs e)
    {
        if (Lb.SelectedItem is Row r) DeleteRow(r);
    }

    void DeleteAll_Click(object s, RoutedEventArgs e)
    {
        if (rows.Count == 0) return;
        if (MessageBox.Show(this, "Delete all servers?", "Delete all", MessageBoxButton.YesNo, MessageBoxImage.Warning) != MessageBoxResult.Yes) return;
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
        rows[i] = new Row(edited);
        Lb.SelectedIndex = i;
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
                      "Pinning trusts THIS certificate only, even if expired. The app already does this by itself when the normal check fails. Use this to force it on a network you trust.\n\nPin it";
            if (MessageBox.Show(this, msg + "?", "Pin certificate", MessageBoxButton.YesNo, MessageBoxImage.Warning) != MessageBoxResult.Yes) return;
            r.S.Pin = c.Hash;
            r.Refresh();
            Save();
            ShowInfo("Certificate pinned. Reconnect to apply");
        }
        catch (Exception ex) { ShowInfo(ex.Message, true); }
    }
}

public static class InputBox
{
    public static string Ask(Window owner, string title)
    {
        var w = new Window
        {
            Title = title, Width = 440, Height = 150, Owner = owner, ResizeMode = ResizeMode.NoResize,
            WindowStartupLocation = WindowStartupLocation.CenterOwner, Background = Brushes.Black
        };
        var tb = new TextBox
        {
            Margin = new Thickness(12), Height = 30, Background = new SolidColorBrush(Color.FromRgb(11, 11, 11)),
            Foreground = Brushes.White, CaretBrush = Brushes.White, VerticalContentAlignment = VerticalAlignment.Center,
            BorderBrush = new SolidColorBrush(Color.FromRgb(38, 38, 38))
        };
        string res = null;
        var ok = new Button { Content = "OK", Width = 80, Height = 30, IsDefault = true, Margin = new Thickness(12, 0, 12, 0), HorizontalAlignment = HorizontalAlignment.Right };
        ok.Click += (_, _) => { res = tb.Text.Trim(); w.Close(); };
        var sp = new StackPanel();
        sp.Children.Add(tb);
        sp.Children.Add(ok);
        w.Content = sp;
        w.Loaded += (_, _) => tb.Focus();
        w.ShowDialog();
        return res;
    }
}
