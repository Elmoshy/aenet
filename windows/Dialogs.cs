using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Interop;
using System.Windows.Media;
using System.Windows.Media.Imaging;

namespace BatV2;

/// small dark dialogs used by the main window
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

    public static Border Btn(string text, bool primary) => new Border
    {
        CornerRadius = new CornerRadius(10), Padding = new Thickness(22, 9, 22, 9), Margin = new Thickness(8, 0, 0, 0),
        Cursor = Cursors.Hand, BorderThickness = new Thickness(1.5),
        Background = B(primary ? "#FFFFFF" : "#0B0B0B"), BorderBrush = B(primary ? "#FFFFFF" : "#262626"),
        Child = new TextBlock { Text = text, FontSize = 14, FontWeight = FontWeights.SemiBold, Foreground = primary ? Brushes.Black : Brushes.White }
    };

    static TextBox Mono(string text, double maxHeight) => new TextBox
    {
        Text = text, IsReadOnly = true, TextWrapping = TextWrapping.Wrap, FontFamily = new FontFamily("Consolas"), FontSize = 11,
        Background = B("#0B0B0B"), Foreground = Brushes.White, BorderBrush = B("#262626"), BorderThickness = new Thickness(1.5),
        Padding = new Thickness(8), MaxHeight = maxHeight, VerticalScrollBarVisibility = ScrollBarVisibility.Auto
    };

    /// QR code and link of one server, with a copy button
    public static void Share(Window owner, Server s)
    {
        string link;
        try { link = LinkBuilder.Build(s); }
        catch (Exception e) { MessageBox.Show(owner, e.Message, "Share", MessageBoxButton.OK, MessageBoxImage.Warning); return; }

        var w = new Window
        {
            Title = s.Name, Width = 380, SizeToContent = SizeToContent.Height, Owner = owner, ResizeMode = ResizeMode.NoResize,
            WindowStartupLocation = WindowStartupLocation.CenterOwner, Background = Brushes.Black
        };
        DarkTitle(w);
        var panel = new StackPanel { Margin = new Thickness(20, 16, 20, 16) };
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
            qr = new Border { Background = Brushes.White, Padding = new Thickness(8), CornerRadius = new CornerRadius(8), HorizontalAlignment = HorizontalAlignment.Center, Child = img };
        }
        catch
        {
            qr = new TextBlock { Text = "The link is too long for a QR code. Copy it instead.", Foreground = B("#8A8A8A"), TextWrapping = TextWrapping.Wrap };
        }
        panel.Children.Add(qr);
        var box = Mono(link, 80);
        box.Margin = new Thickness(0, 12, 0, 0);
        panel.Children.Add(box);
        panel.Children.Add(new TextBlock
        {
            Text = "Anyone who has this link or QR can use the server.", Foreground = B("#8A8A8A"), FontSize = 12,
            TextWrapping = TextWrapping.Wrap, Margin = new Thickness(0, 8, 0, 12)
        });

        var copy = Btn("Copy link", true);
        var close = Btn("Close", false);
        copy.MouseLeftButtonUp += (_, __) =>
        {
            try { Clipboard.SetText(link); ((TextBlock)copy.Child).Text = "Copied"; } catch { }
        };
        close.MouseLeftButtonUp += (_, __) => w.Close();
        var bar = new StackPanel { Orientation = Orientation.Horizontal, HorizontalAlignment = HorizontalAlignment.Right };
        bar.Children.Add(close);
        bar.Children.Add(copy);
        panel.Children.Add(bar);
        w.Content = panel;
        w.ShowDialog();
    }

    public static void Text(Window owner, string title, string text)
    {
        var w = new Window
        {
            Title = title, Width = 560, Height = 420, Owner = owner,
            WindowStartupLocation = WindowStartupLocation.CenterOwner, Background = Brushes.Black
        };
        DarkTitle(w);
        var tb = Mono(text, double.PositiveInfinity);
        tb.Margin = new Thickness(16, 16, 16, 8);
        var copy = Btn("Copy", true);
        var close = Btn("Close", false);
        copy.MouseLeftButtonUp += (_, __) => { try { Clipboard.SetText(text); } catch { } };
        close.MouseLeftButtonUp += (_, __) => w.Close();
        var bar = new StackPanel { Orientation = Orientation.Horizontal, HorizontalAlignment = HorizontalAlignment.Right, Margin = new Thickness(16, 0, 16, 14) };
        bar.Children.Add(close);
        bar.Children.Add(copy);
        var grid = new Grid();
        grid.RowDefinitions.Add(new RowDefinition { Height = new GridLength(1, GridUnitType.Star) });
        grid.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        Grid.SetRow(tb, 0);
        Grid.SetRow(bar, 1);
        grid.Children.Add(tb);
        grid.Children.Add(bar);
        w.Content = grid;
        w.ShowDialog();
    }
}
