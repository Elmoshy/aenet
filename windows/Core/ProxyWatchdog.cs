using System.Diagnostics;
using System.Net;
using System.Net.Sockets;
using Microsoft.Win32;

namespace BatV2;

/// <summary>
/// The one case the app cannot cover itself: AENET dying without a chance to clean up
/// (End task, a crash inside the runtime, a power cut). On first run the app installs this as a
/// per-user scheduled task, and the task runs the same AENET.exe once a minute with --proxy-guard.
/// A run only ever touches AENET's own proxy: it puts back the settings saved before AENET switched
/// the system proxy on, and it leaves any other proxy exactly as it found it.
/// </summary>
public static class ProxyWatchdog
{
    public const string TaskName = "AENET Proxy Guard";
    public const string Flag = "--proxy-guard";
    public const string SelfTestFlag = "--proxy-guard-self-test";
    const string InternetSettings = @"Software\Microsoft\Windows\CurrentVersion\Internet Settings";
    const string BackupKey = @"Software\AENET\ProxyBackup";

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

    public static bool Installed()
    {
        InstalledCached = Run("schtasks.exe", "/Query /TN \"" + TaskName + "\"", 10000) == 0;
        return InstalledCached;
    }

    /// <summary>install the guard once. false = this machine refused it, and the app still covers every normal exit and crash</summary>
    public static bool EnsureInstalled()
    {
        try
        {
            if (Installed()) return true;
            var exe = System.Reflection.Assembly.GetExecutingAssembly().Location;
            if (string.IsNullOrEmpty(exe) || !File.Exists(exe)) return false;
            var args = "/Create /F /SC MINUTE /MO 1 /RL LIMITED /TN \"" + TaskName + "\" /TR \"\\\"" + exe + "\\\" " + Flag + "\"";
            var ok = Run("schtasks.exe", args, 20000) == 0;
            Log(ok
                ? "guard: installed the scheduled task (runs every minute)"
                : "guard: this machine refused the scheduled task; the app still covers normal exits and crashes");
            InstalledCached = ok;
            return ok;
        }
        catch (Exception e)
        {
            Log("guard: install failed: " + e.Message);
            return false;
        }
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

    /// <summary>one run of the scheduled task: fix a proxy that points at a port nobody answers on</summary>
    public static int RunOnce()
    {
        try
        {
            if (AppRunning()) return 0;                             // the app owns the proxy while it runs
            if (!SystemProxy.IsOn(Engine.Http)) return 0;           // not our proxy: never touch it
            if (SystemProxy.Listening(Engine.Http, 500)) return 0;  // something still answers there: leave it
            Log("guard: AENET is not running and nothing answers on 127.0.0.1:" + Engine.Http + "; putting the system proxy back");
            SystemProxy.Disable(Engine.Http, "guard: the app was gone");
            return 0;
        }
        catch (Exception e)
        {
            Log("guard: run failed: " + e.Message);
            return 1;
        }
    }

    /// <summary>is the AENET window alive in this session</summary>
    static bool AppRunning()
    {
        try
        {
            using var mutex = Mutex.OpenExisting(@"Local\AENET-single-instance");
            return true;
        }
        catch { }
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
    /// answers, a proxy left behind by a killed app is put back, and a proxy that is not ours is
    /// never touched. Writes the report to %TEMP%\aenet-proxy-guard.txt and returns 0 when it passed.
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
        try
        {
            // 1. the user's own proxy is saved, and ours only goes on because the port really answers
            WriteProxy("corp.example:8080", 1);
            var listener = new TcpListener(IPAddress.Loopback, Engine.Http);
            listener.Start();
            var enabled = SystemProxy.Enable(Engine.Http, "self test");
            var now = ReadProxy();
            Check("the proxy goes on for a listening port", enabled);
            Check("windows points at 127.0.0.1:10809", now.server == "127.0.0.1:10809" && now.enable == 1, now.server ?? "none");
            listener.Stop();

            // 2. the engine is gone (the kill case): the guard puts the user's settings back
            RunOnce();
            now = ReadProxy();
            Check("the guard restores the user's own proxy", now.server == "corp.example:8080" && now.enable == 1, now.server ?? "none");
            Check("the backup key is gone after restoring", !BackupExists());

            // 3. an old build left our proxy on with no backup: the guard turns it off
            WriteProxy("127.0.0.1:10809", 1);
            RunOnce();
            Check("the guard turns our proxy off when there is no backup", ReadProxy().enable == 0);

            // 4. a proxy that is not ours is never touched
            WriteProxy("other.example:3128", 1);
            RunOnce();
            now = ReadProxy();
            Check("another app's proxy is left alone", now.server == "other.example:3128" && now.enable == 1, now.server ?? "none");

            // 5. a tunnel that still answers is left alone even while the app is not running
            WriteProxy("127.0.0.1:10809", 1);
            var live = new TcpListener(IPAddress.Loopback, Engine.Http);
            live.Start();
            RunOnce();
            Check("a proxy that still answers is left alone", ReadProxy().enable == 1);
            live.Stop();
            WriteProxy("corp.example:8080", 0);

            // 6. the scheduled task can be installed and removed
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
