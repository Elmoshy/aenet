using System.IO;
using System.Windows;

namespace BatV2;

public partial class App : Application
{
    static Mutex single;
    static EventWaitHandle showEvent;

    static void Cleanup()
    {
        try { Engine.Stop(); } catch { }
        try { SystemProxy.Set(false, Engine.Http); } catch { }
        try { SystemProxy.ResetIfOurs(); } catch { }      // safety net: never leave our proxy on after we are gone
    }

    protected override void OnStartup(StartupEventArgs e)
    {
        // the UI preview renderer runs alone: no single instance, no proxy, no engine
        if (e.Args.Length >= 2 && e.Args[0].Trim('"') == "--shot")
        {
            // StartupUri is left alone: WPF creates that window after this method returns,
            // and the renderer exits the process before then
            try
            {
                Shot.Run(e.Args[1].Trim('"'));
                Environment.Exit(0);
            }
            catch (Exception ex)
            {
                try { File.WriteAllText(Path.Combine(Path.GetTempPath(), "aenet-shot-error.txt"), ex.ToString()); } catch { }
                Environment.Exit(1);
            }
            return;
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

        SystemProxy.ResetIfOurs(); // leftover from a kill or a power cut
        KillStraysAtStart();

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
