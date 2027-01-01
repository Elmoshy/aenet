using System.Diagnostics;
using System.Net;
using System.Net.Sockets;
using System.Security;
using System.Text;
using Microsoft.Win32;

namespace BatV2;

/// <summary>
/// Covers the one case the app cannot cover itself: AENET dying without a chance to clean up
/// (End task, a crash inside the runtime, a power cut).
///
/// A small guard process (<c>AENET.exe --proxy-guard</c>) runs for the whole session with no window
/// and no console. Every five seconds it reads ProxyEnable/ProxyServer and tries one TCP connection
/// to 127.0.0.1:10809. When the app is gone and nothing answers on our port, it puts the user's own
/// proxy settings back. It writes to the registry only when something really changes, so a healthy
/// machine costs five seconds of two reads and nothing else.
///
/// The guard is started at logon by a per-user scheduled task the app installs for itself. The task
/// runs once a minute as a fallback and only makes sure the guard is alive; IgnoreNew keeps it from
/// piling up. A run only ever touches AENET's own proxy.
/// </summary>
public static class ProxyWatchdog
{
    public const string TaskName = "AENET Proxy Guard";
    /// the guard process: runs for the whole session
    public const string GuardFlag = "--proxy-guard";
    /// what the scheduled task runs: make sure the guard is alive, then leave
    public const string EnsureFlag = "--proxy-guard-ensure";
    /// the build's end-to-end check of the whole promise
    public const string SelfTestFlag = "--proxy-guard-self-test";

    const string WindowMutex = @"Local\AENET-single-instance";
    const string GuardMutex = @"Local\AENET-proxy-guard";
    const string InternetSettings = @"Software\Microsoft\Windows\CurrentVersion\Internet Settings";
    const string BackupKey = @"Software\AENET\ProxyBackup";

    /// how often the guard looks: five seconds, so a killed app costs seconds, not a minute
    public const int CheckEveryMs = 5000;

    /// kept for the build that still starts the guard the old way
    public const string Flag = GuardFlag;

    /// kept for the same reason: one check, then leave
    public static int RunOnce()
    {
        Tick();
        return 0;
    }

    public static string SelfTestReport => Path.Combine(Path.GetTempPath(), "aenet-proxy-guard.txt");

    static readonly object logGate = new object();

    /// <summary>the answer to "is the guard installed"; the settings page asks on every repaint</summary>
    public static bool InstalledCached { get; private set; }

    /// <summary>every change to the system proxy is written down next to servers.json</summary>
    public static void Log(string line)
    {
        try
        {
            lock (logGate)
            {
                var path = Path.Combine(Store.Dir, "proxy.log");
                var stamp = DateTime.Now.ToString("yyyy-MM-dd HH:mm:ss");
                try
                {
                    var info = new FileInfo(path);
                    if (info.Exists && info.Length > 64 * 1024)
                    {
                        var keep = File.ReadAllText(path);
                        File.WriteAllText(path, keep.Substring(keep.Length - 32 * 1024));
                    }
                }
                catch { }
                File.AppendAllText(path, stamp + "  " + line + Environment.NewLine);
            }
        }
        catch { }
    }

    // ---------------------------------------------------------------- the guard process

    /// <summary>
    /// the guard itself: one per session, no window, no console, never exits on its own.
    /// Returns only when this session already had a guard.
    /// </summary>
    public static int RunForever()
    {
        Mutex mine;
        bool first;
        try
        {
            mine = new Mutex(true, GuardMutex, out first);
        }
        catch
        {
            return 0;
        }
        if (!first)
        {
            mine.Dispose();
            return 0;
        }
        Log("guard: watching the system proxy every " + (CheckEveryMs / 1000) + " seconds");
        while (true)
        {
            try { Tick(); }
            catch (Exception e) { Log("guard: check failed: " + e.Message); }
            Thread.Sleep(CheckEveryMs);
        }
    }

    /// <summary>one look: fix a proxy that points at a port nobody answers on</summary>
    public static void Tick()
    {
        if (AppRunning()) return;                             // the app owns the proxy while it runs
        if (!SystemProxy.IsOn(Engine.Http)) return;           // not our proxy: never touch it
        if (SystemProxy.Listening(Engine.Http, 500)) return;  // something still answers there: leave it
        Log("guard: AENET is not running and nothing answers on 127.0.0.1:" + Engine.Http + "; putting the system proxy back");
        SystemProxy.Disable(Engine.Http, "guard: the app was gone");
    }

    /// <summary>what the scheduled task runs: keep exactly one guard alive, then leave</summary>
    public static int EnsureRunning()
    {
        try
        {
            if (!GuardRunning()) StartGuard();
        }
        catch (Exception e) { Log("guard: could not start the guard: " + e.Message); }
        return 0;
    }

    public static bool GuardRunning()
    {
        try
        {
            using var m = Mutex.OpenExisting(GuardMutex);
            return true;
        }
        catch { return false; }
    }

    /// <summary>start the guard process detached: it must outlive the app and has no window</summary>
    public static Process StartGuard()
    {
        if (GuardRunning()) return null;
        var exe = System.Reflection.Assembly.GetExecutingAssembly().Location;
        if (string.IsNullOrEmpty(exe) || !File.Exists(exe)) return null;
        return Process.Start(new ProcessStartInfo
        {
            FileName = exe,
            Arguments = GuardFlag,
            UseShellExecute = false,
            CreateNoWindow = true,
            WorkingDirectory = Path.GetDirectoryName(exe)
        });
    }

    /// <summary>is the AENET window alive in this session (the mutex it holds while it runs)</summary>
    static bool AppRunning()
    {
        try
        {
            using var mutex = Mutex.OpenExisting(WindowMutex);
            return true;
        }
        catch (WaitHandleCannotBeOpenedException) { return false; }
        catch { }
        // only when the mutex itself cannot be read: fall back to the process list
        try
        {
            var self = Process.GetCurrentProcess().Id;
            foreach (var p in Process.GetProcessesByName("AENET"))
            {
                try
                {
                    if (p.Id != self && !p.HasExited) return true;
                }
                catch { }
                finally { try { p.Dispose(); } catch { } }
            }
        }
        catch { }
        return false;
    }

    // ---------------------------------------------------------------- the scheduled task

    public static bool Installed()
    {
        InstalledCached = Run("schtasks.exe", "/Query /TN \"" + TaskName + "\"", 10000) == 0;
        return InstalledCached;
    }

    /// <summary>install the task once. false = this machine refused it, and the app still starts the guard itself</summary>
    public static bool EnsureInstalled()
    {
        try
        {
            if (Installed()) return true;
            var exe = System.Reflection.Assembly.GetExecutingAssembly().Location;
            if (string.IsNullOrEmpty(exe) || !File.Exists(exe)) return false;
            var ok = InstallFromXml(exe) || InstallFromCommandLine(exe);
            Log(ok
                ? "guard: installed the scheduled task (starts the guard at logon, checks it every minute)"
                : "guard: this machine refused the scheduled task; the app still starts the guard itself");
            InstalledCached = ok;
            return ok;
        }
        catch (Exception e)
        {
            Log("guard: install failed: " + e.Message);
            return false;
        }
    }

    /// <summary>
    /// the exact task: a logon trigger, a one-minute repetition as the fallback, IgnoreNew so the runs
    /// cannot pile up, no time limit, and the guard mode as the action
    /// </summary>
    static bool InstallFromXml(string exe)
    {
        try
        {
            var path = Path.Combine(Path.GetTempPath(), "aenet-guard-task.xml");
            File.WriteAllText(path, TaskXml(exe), Encoding.Unicode);
            var ok = Run("schtasks.exe", "/Create /F /TN \"" + TaskName + "\" /XML \"" + path + "\"", 20000) == 0;
            try { File.Delete(path); } catch { }
            return ok;
        }
        catch { return false; }
    }

    static string TaskXml(string exe)
    {
        var command = SecurityElement.Escape(exe);
        return "<?xml version=\"1.0\" encoding=\"UTF-16\"?>\r\n" +
               "<Task version=\"1.2\" xmlns=\"http://schemas.microsoft.com/windows/2004/02/mit/task\">\r\n" +
               "  <RegistrationInfo>\r\n" +
               "    <Description>Starts the AENET proxy guard at logon and keeps it alive. The guard puts the system proxy back when AENET is killed outright or the power goes out.</Description>\r\n" +
               "  </RegistrationInfo>\r\n" +
               "  <Triggers>\r\n" +
               "    <LogonTrigger><Enabled>true</Enabled></LogonTrigger>\r\n" +
               "    <CalendarTrigger>\r\n" +
               "      <StartBoundary>2020-01-01T00:00:00</StartBoundary>\r\n" +
               "      <Enabled>true</Enabled>\r\n" +
               "      <Repetition><Interval>PT1M</Interval><StopAtDurationEnd>false</StopAtDurationEnd></Repetition>\r\n" +
               "      <ScheduleByDay><DaysInterval>1</DaysInterval></ScheduleByDay>\r\n" +
               "    </CalendarTrigger>\r\n" +
               "  </Triggers>\r\n" +
               "  <Settings>\r\n" +
               "    <MultipleInstancesPolicy>IgnoreNew</MultipleInstancesPolicy>\r\n" +
               "    <DisallowStartIfOnBatteries>false</DisallowStartIfOnBatteries>\r\n" +
               "    <StopIfGoingOnBatteries>false</StopIfGoingOnBatteries>\r\n" +
               "    <AllowHardTerminate>true</AllowHardTerminate>\r\n" +
               "    <StartWhenAvailable>true</StartWhenAvailable>\r\n" +
               "    <RunOnlyIfNetworkAvailable>false</RunOnlyIfNetworkAvailable>\r\n" +
               "    <IdleSettings><StopOnIdleEnd>false</StopOnIdleEnd><RestartOnIdle>false</RestartOnIdle></IdleSettings>\r\n" +
               "    <AllowStartOnDemand>true</AllowStartOnDemand>\r\n" +
               "    <Enabled>true</Enabled>\r\n" +
               "    <Hidden>false</Hidden>\r\n" +
               "    <RunOnlyIfIdle>false</RunOnlyIfIdle>\r\n" +
               "    <WakeToRun>false</WakeToRun>\r\n" +
               "    <ExecutionTimeLimit>PT0S</ExecutionTimeLimit>\r\n" +
               "    <Priority>7</Priority>\r\n" +
               "  </Settings>\r\n" +
               "  <Actions Context=\"Author\">\r\n" +
               "    <Exec>\r\n" +
               "      <Command>" + command + "</Command>\r\n" +
               "      <Arguments>" + EnsureFlag + "</Arguments>\r\n" +
               "    </Exec>\r\n" +
               "  </Actions>\r\n" +
               "</Task>\r\n";
    }

    /// <summary>the plain form, for a machine that will not take the XML</summary>
    static bool InstallFromCommandLine(string exe)
    {
        try
        {
            var args = "/Create /F /SC MINUTE /MO 1 /RL LIMITED /TN \"" + TaskName + "\" /TR \"\\\"" + exe + "\\\" " + EnsureFlag + "\"";
            return Run("schtasks.exe", args, 20000) == 0;
        }
        catch { return false; }
    }

    public static void Remove()
    {
        try
        {
            Run("schtasks.exe", "/Delete /F /TN \"" + TaskName + "\"", 10000);
            InstalledCached = false;
        }
        catch { }
    }

    static int Run(string file, string args, int timeoutMs)
    {
        try
        {
            var psi = new ProcessStartInfo
            {
                FileName = file,
                Arguments = args,
                UseShellExecute = false,
                CreateNoWindow = true,
                RedirectStandardOutput = true,
                RedirectStandardError = true
            };
            using var p = Process.Start(psi);
            if (p == null) return -1;
            if (!p.WaitForExit(timeoutMs))
            {
                try { p.Kill(); } catch { }
                return -1;
            }
            return p.ExitCode;
        }
        catch { return -1; }
    }

    // ---------------------------------------------------------------- self test, run by the build

    /// <summary>
    /// Walks the whole promise on a real Windows machine: the proxy only goes on for a port that
    /// answers, the guard leaves it alone while the app is alive, and it puts it back within seconds
    /// once the app is gone. Writes the report to %TEMP%\aenet-proxy-guard.txt, returns 0 when it passed.
    /// </summary>
    public static int SelfTest()
    {
        var report = new List<string>();
        var ok = true;
        void Check(string what, bool pass, string detail = "")
        {
            report.Add((pass ? "PASS  " : "FAIL  ") + what + (detail.Length > 0 ? "  (" + detail + ")" : ""));
            if (!pass) ok = false;
        }

        var old = ReadProxy();
        Process guard = null;
        Mutex pretend = null;
        TcpListener listener = null;
        try
        {
            // 1. the user's own proxy is saved, and ours only goes on because the port really answers
            WriteProxy("corp.example:8080", 1);
            listener = new TcpListener(IPAddress.Loopback, Engine.Http);
            listener.Start();
            var enabled = SystemProxy.Enable(Engine.Http, "self test");
            var now = ReadProxy();
            Check("the proxy goes on for a listening port", enabled);
            Check("windows points at 127.0.0.1:10809", now.server == "127.0.0.1:10809" && now.enable == 1, now.server ?? "none");

            // 2. the app is gone (the kill case): the guard puts the user's settings back
            Tick();
            now = ReadProxy();
            Check("the guard restores the user's own proxy", now.server == "corp.example:8080" && now.enable == 1, now.server ?? "none");
            Check("the backup key is gone after restoring", !BackupExists());

            // 3. an old build left our proxy on with no backup: the guard turns it off
            WriteProxy("127.0.0.1:10809", 1);
            Tick();
            Check("the guard turns our proxy off when there is no backup", ReadProxy().enable == 0);

            // 4. a proxy that is not ours is never touched
            WriteProxy("other.example:3128", 1);
            Tick();
            now = ReadProxy();
            Check("another app's proxy is left alone", now.server == "other.example:3128" && now.enable == 1, now.server ?? "none");

            // 5. a tunnel that still answers is left alone even while the app is not running
            WriteProxy("127.0.0.1:10809", 1);
            Tick();
            Check("a proxy that still answers is left alone", ReadProxy().enable == 1);
            WriteProxy("corp.example:8080", 0);

            // 6. the guard process: quiet while the app lives, and it reacts in seconds when the app dies
            listener.Stop();
            pretend = new Mutex(true, WindowMutex, out var first);
            if (!first) { pretend.Dispose(); pretend = null; }
            guard = StartGuard();
            Thread.Sleep(1000);
            Check("the guard process starts", guard != null && !guard.HasExited);
            listener = new TcpListener(IPAddress.Loopback, Engine.Http);
            listener.Start();
            WriteProxy("127.0.0.1:10809", 1);
            Thread.Sleep(2 * CheckEveryMs + 1500);
            Check("the guard leaves the proxy alone while the app runs", ReadProxy().enable == 1);

            listener.Stop();                       // xray died with the app
            pretend.Dispose();                     // and the app itself is gone
            pretend = null;
            var sw = Stopwatch.StartNew();
            while (sw.ElapsedMilliseconds < 20000 && ReadProxy().enable != 0) Thread.Sleep(100);
            var gap = sw.ElapsedMilliseconds;
            Check("the guard turns the proxy off within seconds of the app dying", gap < 20000 && ReadProxy().enable == 0,
                (gap / 1000.0).ToString("0.0") + " s after the app was gone");

            // 7. the scheduled task can be installed and removed
            var installed = EnsureInstalled();
            Check("the guard task installs", installed && Installed());
            Remove();
            Check("the guard task is removed", !Installed());
        }
        catch (Exception e)
        {
            Check("the self test ran without an exception", false, e.Message);
        }
        finally
        {
            try { if (listener != null) listener.Stop(); } catch { }
            try { if (pretend != null) pretend.Dispose(); } catch { }
            try { if (guard != null && !guard.HasExited) { guard.Kill(); guard.WaitForExit(2000); } } catch { }
            WriteProxy(old.server, old.enable);
        }
        try { File.WriteAllLines(SelfTestReport, report); } catch { }
        return ok ? 0 : 1;
    }

    static (string server, int enable) ReadProxy()
    {
        try
        {
            using var k = Registry.CurrentUser.OpenSubKey(InternetSettings, false);
            var server = k?.GetValue("ProxyServer") as string;
            var enable = k?.GetValue("ProxyEnable", 0) is int e ? e : 0;
            return (server, enable);
        }
        catch { return (null, 0); }
    }

    static void WriteProxy(string server, int enable)
    {
        try
        {
            using var k = Registry.CurrentUser.OpenSubKey(InternetSettings, true);
            if (k == null) return;
            if (server == null) k.DeleteValue("ProxyServer", false);
            else k.SetValue("ProxyServer", server);
            k.SetValue("ProxyEnable", enable, RegistryValueKind.DWord);
        }
        catch { }
    }

    static bool BackupExists()
    {
        try
        {
            using var k = Registry.CurrentUser.OpenSubKey(BackupKey, false);
            return k != null;
        }
        catch { return false; }
    }
}
