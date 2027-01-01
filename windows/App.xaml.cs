using System.Windows;

namespace BatV2;

public partial class App : Application
{
    static Mutex single;
    static EventWaitHandle showEvent;

    static void Cleanup()
    {
        try { Engine.Stop(); } catch { }
        try { SystemProxy.Disable(Engine.Http, "the app is closing"); } catch { }
        try { SystemProxy.ResetIfOurs(Engine.Http); } catch { }   // safety net: never leave our proxy on after we are gone
    }

    protected override void OnStartup(StartupEventArgs e)
    {
        // the scheduled task runs this same exe once a minute: put back a proxy that a killed app
        // left behind, then leave without a window
        if (e.Args.Any(a => a == ProxyWatchdog.Flag))
        {
            // Environment.Exit, not Shutdown: the exit code is what tells the task how it went, and no
            // window may appear in this mode
            Environment.Exit(ProxyWatchdog.RunOnce());
        }
        // the build runs this on a real Windows machine: it walks the whole proxy promise and writes a report
        if (e.Args.Any(a => a == ProxyWatchdog.SelfTestFlag))
        {
            Environment.Exit(ProxyWatchdog.SelfTest());
        }

        bool first;
        single = new Mutex(true, @"Local\AENET-single-instance", out first);
        showEvent = new EventWaitHandle(false, EventResetMode.AutoReset, @"Local\AENET-show");
        if (!first)
        {
            // already running (maybe hidden in the tray): ask that window to come forward
            try { showEvent.Set(); } catch { }
            Shutdown();
            return;
        }

        // the first instance listens for "show yourself" from a second launch
        new Thread(() =>
        {
            while (showEvent.WaitOne())
                Dispatcher.BeginInvoke(new Action(() => (Application.Current.MainWindow as BatV2.MainWindow)?.RestoreFromTray()));
        }) { IsBackground = true }.Start();

        SystemProxy.ResetIfOurs(Engine.Http); // leftover from a kill or a power cut
        KillStraysAtStart();
        // the guard that covers a hard kill (End task, a power cut) is installed from inside the app,
        // once, in the background: a normal user never runs a script
        new Thread(() => { try { ProxyWatchdog.EnsureInstalled(); } catch { } }) { IsBackground = true }.Start();

        // if we crash, never leave the system proxy pointing at a dead port
        DispatcherUnhandledException += (s, ev) =>
        {
            Cleanup();
            try { Dlg.Info(null, "ÆNET", "ÆNET hit an error and will close.\n\n" + ev.Exception.Message); }
            catch { MessageBox.Show("ÆNET hit an error and will close.\n\n" + ev.Exception.Message, "ÆNET"); }
            ev.Handled = true;
            Shutdown(1);
        };
        AppDomain.CurrentDomain.UnhandledException += (s, ev) => Cleanup();
        Exit += (s, ev) => Cleanup();
        AppDomain.CurrentDomain.ProcessExit += (s, ev) => Cleanup();

        base.OnStartup(e);
    }

    static void KillStraysAtStart()
    {
        try { Engine.KillStrays(); } catch { }
    }
}
