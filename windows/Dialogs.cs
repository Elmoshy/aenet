using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Interop;
using System.Windows.Media;
using System.Windows.Media.Effects;
using System.Windows.Media.Imaging;

namespace BatV2;

/// The dark dialogs of the app: one rounded frame used for confirmations, messages, text input, share and log.
public static class Dlg
{
    [DllImport("dwmapi.dll")]
    static extern int DwmSetWindowAttribute(IntPtr h, int attr, ref int v, int size);

    public static Brush B(string hex) => (Brush)new BrushConverter().ConvertFromString(hex);

    public static void DarkTitle(Window w)
    {
        w.SourceInitialized += (_, __) =>
        {
            int v = 1;
            var h = new WindowInteropHelper(w).Handle;
            if (DwmSetWindowAttribute(h, 20, ref v, 4) != 0) DwmSetWindowAttribute(h, 19, ref v, 4);
        };
    }

    /// primary = white button, danger = red button, otherwise a quiet outlined button
    public static Border Btn(string text, bool primary, bool danger = false)
    {
        var bg = danger ? "#FF5252" : primary ? "#FFFFFF" : "#0B0B0B";
        var line = danger ? "#FF5252" : primary ? "#FFFFFF" : "#262626";
        return new Border
        {
            CornerRadius = new CornerRadius(10), Padding = new Thickness(22, 9, 22, 9), Margin = new Thickness(8, 0, 0, 0),
            Cursor = Cursors.Hand, BorderThickness = new Thickness(1.5), MinWidth = 76,
            Background = B(bg), BorderBrush = B(line),
            Child = new TextBlock
            {
                Text = text, FontSize = 14, FontWeight = FontWeights.SemiBold, TextAlignment = TextAlignment.Center,
                Foreground = primary && !danger ? Brushes.Black : Brushes.White
            }
        };
    }

    static TextBlock Message(string text) => new TextBlock
    {
        Text = text, Foreground = B("#BDBDBD"), FontSize = 14, TextWrapping = TextWrapping.Wrap, Margin = new Thickness(0, 10, 0, 18)
    };

    static StackPanel Bar() => new StackPanel { Orientation = Orientation.Horizontal, HorizontalAlignment = HorizontalAlignment.Right };

    static TextBox Mono(string text, double maxHeight) => new TextBox
    {
        Text = text, IsReadOnly = true, TextWrapping = TextWrapping.Wrap, FontFamily = new FontFamily("Consolas"), FontSize = 11,
        Background = B("#000000"), Foreground = Brushes.White, BorderBrush = B("#262626"), BorderThickness = new Thickness(1.5),
        Padding = new Thickness(8), MaxHeight = maxHeight, VerticalScrollBarVisibility = ScrollBarVisibility.Hidden
    };

    /// a scrolling box with no scrollbar and the bottom fade over it, inset so the box's own border stays visible
    static Grid Scrolled(TextBox box, double height)
    {
        var g = new Grid();
        g.Children.Add(box);
        var fade = ScrollFade.Make(height, "#000000");
        fade.Margin = new Thickness(2, 0, 2, 2);
        g.Children.Add(fade);
        ScrollFade.Attach(box, fade);
        return g;
    }

    /// borderless rounded window: title, close cross, then the body. Escape closes it, the frame drags it.
    public static Window Frame(Window owner, string title, double width, UIElement body)
    {
        bool hasOwner = owner != null && owner.IsLoaded && owner.IsVisible;
        var w = new Window
        {
            WindowStyle = WindowStyle.None, AllowsTransparency = true, Background = Brushes.Transparent, ShowInTaskbar = false,
            ResizeMode = ResizeMode.NoResize, SizeToContent = SizeToContent.Height, Width = width + 40,
            WindowStartupLocation = hasOwner ? WindowStartupLocation.CenterOwner : WindowStartupLocation.CenterScreen,
            Topmost = !hasOwner
        };
        if (hasOwner) w.Owner = owner;

        var head = new Grid();
        head.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        head.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        head.Children.Add(new TextBlock { Text = title, Foreground = Brushes.White, FontSize = 17, FontWeight = FontWeights.Bold, TextTrimming = TextTrimming.CharacterEllipsis });
        var x = new TextBlock { Text = "\uE711", FontFamily = new FontFamily("Segoe MDL2 Assets"), FontSize = 12, Foreground = B("#8A8A8A"), Cursor = Cursors.Hand, Padding = new Thickness(6), VerticalAlignment = VerticalAlignment.Center };
        x.MouseEnter += (_, __) => x.Foreground = Brushes.White;
        x.MouseLeave += (_, __) => x.Foreground = B("#8A8A8A");
        x.MouseLeftButtonUp += (_, __) => w.Close();
        Grid.SetColumn(x, 1);
        head.Children.Add(x);

        var inner = new StackPanel();
        inner.Children.Add(head);
        inner.Children.Add(body);

        w.Content = new Border
        {
            Margin = new Thickness(20), Padding = new Thickness(22, 18, 22, 20), CornerRadius = new CornerRadius(16),
            Background = B("#0B0B0B"), BorderBrush = B("#262626"), BorderThickness = new Thickness(1.5), Child = inner,
            Effect = new DropShadowEffect { BlurRadius = 28, ShadowDepth = 0, Opacity = 0.7, Color = Colors.Black }
        };

        w.KeyDown += (_, e) => { if (e.Key == Key.Escape) w.Close(); };
        return w;
    }

    /// yes / no question. true = yes
    public static bool Confirm(Window owner, string title, string message, string yes = "Yes", string no = "No", bool danger = false)
    {
        bool result = false;
        var body = new StackPanel();
        body.Children.Add(Message(message));
        var bar = Bar();
        body.Children.Add(bar);
        var w = Frame(owner, title, 380, body);
        var n = Btn(no, false);
        var y = Btn(yes, true, danger);
        n.MouseLeftButtonUp += (_, __) => w.Close();
        y.MouseLeftButtonUp += (_, __) => { result = true; w.Close(); };
        w.KeyDown += (_, e) => { if (e.Key == Key.Enter) { result = true; w.Close(); } };
        bar.Children.Add(n);
        bar.Children.Add(y);
        w.ShowDialog();
        return result;
    }

    public static void Info(Window owner, string title, string message)
    {
        var body = new StackPanel();
        body.Children.Add(Message(message));
        var bar = Bar();
        body.Children.Add(bar);
        var w = Frame(owner, title, 380, body);
        var ok = Btn("OK", true);
        ok.MouseLeftButtonUp += (_, __) => w.Close();
        w.KeyDown += (_, e) => { if (e.Key == Key.Enter) w.Close(); };
        bar.Children.Add(ok);
        w.ShowDialog();
    }

    /// one line of text. null = cancelled
    public static string Ask(Window owner, string title, string hint, string ok = "OK")
    {
        string result = null;
        var body = new StackPanel();
        body.Children.Add(Message(hint));
        var tb = new TextBox
        {
            Background = Brushes.Transparent, Foreground = Brushes.White, CaretBrush = Brushes.White, BorderThickness = new Thickness(0),
            FontSize = 14, VerticalContentAlignment = VerticalAlignment.Center, Padding = new Thickness(0, 9, 0, 9), SelectionBrush = B("#555555")
        };
        body.Children.Add(new Border
        {
            Background = B("#000000"), BorderBrush = B("#262626"), BorderThickness = new Thickness(1.5), CornerRadius = new CornerRadius(10),
            Padding = new Thickness(12, 0, 12, 0), Margin = new Thickness(0, -6, 0, 18), Child = tb
        });
        var bar = Bar();
        body.Children.Add(bar);
        var w = Frame(owner, title, 440, body);
        var c = Btn("Cancel", false);
        var o = Btn(ok, true);
        c.MouseLeftButtonUp += (_, __) => w.Close();
        o.MouseLeftButtonUp += (_, __) => { result = tb.Text.Trim(); w.Close(); };
        w.KeyDown += (_, e) => { if (e.Key == Key.Enter) { result = tb.Text.Trim(); w.Close(); } };
        w.Loaded += (_, __) => tb.Focus();
        bar.Children.Add(c);
        bar.Children.Add(o);
        w.ShowDialog();
        return result;
    }

    /// QR code and link of one server, with a copy button
    public static void Share(Window owner, Server s)
    {
        string link;
        try { link = LinkBuilder.Build(s); }
        catch (Exception e) { Info(owner, "Share", e.Message); return; }

        var panel = new StackPanel { Margin = new Thickness(0, 12, 0, 0) };
        UIElement qr;
        try
        {
            var gen = new QRCoder.QRCodeGenerator();
            var data = gen.CreateQrCode(link, QRCoder.QRCodeGenerator.ECCLevel.M);
            var png = new QRCoder.PngByteQRCode(data).GetGraphic(8);
            var bi = new BitmapImage();
            using (var ms = new MemoryStream(png))
            {
                bi.BeginInit();
                bi.CacheOption = BitmapCacheOption.OnLoad;
                bi.StreamSource = ms;
                bi.EndInit();
            }
            bi.Freeze();
            var img = new Image { Source = bi, Width = 260, Height = 260, Stretch = Stretch.Uniform };
            RenderOptions.SetBitmapScalingMode(img, BitmapScalingMode.NearestNeighbor);
            qr = new Border { Background = Brushes.White, Padding = new Thickness(8), CornerRadius = new CornerRadius(10), HorizontalAlignment = HorizontalAlignment.Center, Child = img };
        }
        catch
        {
            qr = new TextBlock { Text = "The link is too long for a QR code. Copy it instead.", Foreground = B("#8A8A8A"), TextWrapping = TextWrapping.Wrap };
        }
        panel.Children.Add(qr);
        var box = Mono(link, 80);
        box.Margin = new Thickness(0, 12, 0, 0);
        panel.Children.Add(Scrolled(box, 24));
        panel.Children.Add(new TextBlock
        {
            Text = "Anyone who has this link or QR can use the server.", Foreground = B("#8A8A8A"), FontSize = 12,
            TextWrapping = TextWrapping.Wrap, Margin = new Thickness(0, 8, 0, 14)
        });
        var bar = Bar();
        panel.Children.Add(bar);
        var w = Frame(owner, s.Name, 360, panel);
        var copy = Btn("Copy link", true);
        var close = Btn("Close", false);
        copy.MouseLeftButtonUp += (_, __) =>
        {
            try { Clipboard.SetText(link); ((TextBlock)copy.Child).Text = "Copied"; } catch { }
        };
        close.MouseLeftButtonUp += (_, __) => w.Close();
        bar.Children.Add(close);
        bar.Children.Add(copy);
        w.ShowDialog();
    }

    public static void Text(Window owner, string title, string text)
    {
        var panel = new StackPanel { Margin = new Thickness(0, 12, 0, 0) };
        var tb = Mono(text, 320);
        tb.Height = 320;
        panel.Children.Add(Scrolled(tb, 32));
        var bar = Bar();
        bar.Margin = new Thickness(0, 14, 0, 0);
        panel.Children.Add(bar);
        var w = Frame(owner, title, 560, panel);
        var copy = Btn("Copy", true);
        var close = Btn("Close", false);
        copy.MouseLeftButtonUp += (_, __) => { try { Clipboard.SetText(text); ((TextBlock)copy.Child).Text = "Copied"; } catch { } };
        close.MouseLeftButtonUp += (_, __) => w.Close();
        bar.Children.Add(close);
        bar.Children.Add(copy);
        w.ShowDialog();
    }
}
