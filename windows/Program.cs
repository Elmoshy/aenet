using System.Windows;

namespace BatV2;

/// <summary>
/// The entry point. The guard modes run before WPF is created, so the guard is a plain process:
/// no window, no console, no WPF loaded. It costs a few megabytes and nothing else.
/// </summary>
public static class Program
{
    [STAThread]
    public static void Main(string[] args)
    {
        var mode = args.Length > 0 ? args[0] : "";
        if (mode == ProxyWatchdog.GuardFlag) Environment.Exit(ProxyWatchdog.RunForever());
        if (mode == ProxyWatchdog.EnsureFlag) Environment.Exit(ProxyWatchdog.EnsureRunning());
        if (mode == ProxyWatchdog.SelfTestFlag) Environment.Exit(ProxyWatchdog.SelfTest());

        var app = new App();
        app.InitializeComponent();
        app.Run();
    }
}
