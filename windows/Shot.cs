using System;
using System.IO;
using System.Windows;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Threading;

namespace BatV2;

/// Renders the window offscreen to PNG, one file per screen and language.
/// Started by the UI preview workflow: AENET.exe --shot <folder>
public static class Shot
{
    // the M31 client area: 1080x2340 at 420dpi
    const double Width = 412;
    const double Height = 892;
    const double Scale = 2;

    public static void Run(string folder)
    {
        try
        {
            Render(folder);
        }
        catch (Exception ex)
        {
            // the workflow prints this file when the render fails
            try { Directory.CreateDirectory(folder); File.WriteAllText(Path.Combine(folder, "error.txt"), ex.ToString()); } catch { }
            try { File.WriteAllText(Path.Combine(Path.GetTempPath(), "aenet-shot-error.txt"), ex.ToString()); } catch { }
            throw;
        }
    }

    static void Render(string folder)
    {
        Directory.CreateDirectory(folder);
        foreach (var language in new[] { "en", "ar" })
        {
            Loc.I.SetChoice(language);
            Seed();
            var window = new MainWindow { ShowActivated = false };
            window.ShotPings();
            foreach (var view in new[] { "servers", "subs", "diag", "settings" })
            {
                window.ShotView(view);
                Save(window, Path.Combine(folder, language + "-" + view + ".png"));
            }
            window.ShotView("servers");
            window.ShotDrawer();
            Save(window, Path.Combine(folder, language + "-drawer.png"));
        }
    }

    /// the same shape of list the Android preview test uses, so the two screens compare
    static void Seed()
    {
        var servers = new[]
        {
            new Server
            {
                Name = "\U0001F1E9\U0001F1EAFrankfurt 1", Protocol = "vless", Address = "198.51.100.2", Port = 443,
                Secret = "preview-only", Network = "tcp", Security = "tls", Sni = "preview.example",
                Pin = "00", AutoPin = true, Favorite = true
            },
            new Server
            {
                Name = "\U0001F1F3\U0001F1F1Amsterdam 19M", Protocol = "trojan", Address = "192.0.2.1", Port = 8443,
                Secret = "preview-only", Network = "ws", Security = "tls", Path = "/ray", AutoPin = true
            },
            new Server
            {
                Name = "A very long preview server name to test truncation", Protocol = "ss", Address = "203.0.113.3",
                Port = 8388, Secret = "preview-only", Method = "aes-256-gcm", Network = "tcp", Security = "none"
            }
        };
        Store.Save(servers);
        Store.SaveSelected(0);
    }

    static void Save(Window window, string path)
    {
        var root = (FrameworkElement)window.Content;
        root.Width = Width;
        root.Height = Height;
        root.Measure(new Size(Width, Height));
        root.Arrange(new Rect(0, 0, Width, Height));
        root.UpdateLayout();
        Settle();

        var bitmap = new RenderTargetBitmap(
            (int)Math.Round(Width * Scale), (int)Math.Round(Height * Scale),
            96 * Scale, 96 * Scale, PixelFormats.Pbgra32);
        bitmap.Render(root);
        var encoder = new PngBitmapEncoder();
        encoder.Frames.Add(BitmapFrame.Create(bitmap));
        using var stream = File.Create(path);
        encoder.Save(stream);
    }

    /// let bindings, layout and the dispatcher finish before the pixels are taken
    static void Settle()
    {
        for (int i = 0; i < 3; i++)
        {
            var frame = new DispatcherFrame();
            Dispatcher.CurrentDispatcher.BeginInvoke(DispatcherPriority.ContextIdle, new Action(() => frame.Continue = false));
            Dispatcher.PushFrame(frame);
        }
    }
}
