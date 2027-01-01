using System.IO;
using System.Diagnostics;
using System.Net;
using System.Net.Http;
using System.Net.Security;
using System.Net.Sockets;
using System.Runtime.InteropServices;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;
using Microsoft.Win32;

namespace BatV2;

public static class SystemProxy
{
    [DllImport("wininet.dll")]
    static extern bool InternetSetOption(IntPtr h, int opt, IntPtr buf, int len);

    const string Key = @"Software\Microsoft\Windows\CurrentVersion\Internet Settings";
    // ASCII on purpose: the Æ spelling belongs to what people read, never to a key
    const string BackupKey = @"Software\AENET\ProxyBackup";
    // builds before the rename wrote the same backup under these keys; they are still read and then cleared
    static readonly string[] OldBackupKeys = { @"Software\ÆNET\ProxyBackup", @"Software\BatV2\ProxyBackup" };
    const string ProxyAddress = "127.0.0.1:10809";
    static readonly string[] Values = { "ProxyServer", "ProxyEnable" };

    static string Address(int port) => "127.0.0.1:" + port;

    /// the proxy value belongs to us: the port the app runs on, or the fixed one old builds wrote
    static bool IsOurs(string value, int port) =>
        value != null
        && (string.Equals(value, Address(port), StringComparison.OrdinalIgnoreCase)
            || string.Equals(value, ProxyAddress, StringComparison.OrdinalIgnoreCase));

    /// is Windows sending every app through our own port right now
    public static bool IsOn(int port)
    {
        try
        {
            using var k = Registry.CurrentUser.OpenSubKey(Key, false);
            if (k == null) return false;
            if (k.GetValue("ProxyEnable", 0) is not int on || on == 0) return false;
            return IsOurs(k.GetValue("ProxyServer") as string, port);
        }
        catch { return false; }
    }

    /// does something really accept a connection on the local port
    public static bool Listening(int port, int timeoutMs = 400)
    {
        try
        {
            using var c = new TcpClient();
            var connect = c.ConnectAsync("127.0.0.1", port);
            if (!connect.Wait(timeoutMs)) return false;
            return c.Connected;
        }
        catch { return false; }
    }

    /// wait for the engine to bind its port, so Windows is never pointed at a closed one
    public static async Task<bool> WaitListeningAsync(int port, int timeoutMs, CancellationToken ct)
    {
        var sw = Stopwatch.StartNew();
        while (sw.ElapsedMilliseconds < timeoutMs)
        {
            if (ct.IsCancellationRequested) return false;
            if (Listening(port, 300)) return true;
            try { await Task.Delay(120, ct); }
            catch (OperationCanceledException) { return false; }
        }
        return Listening(port, 300);
    }

    /// <summary>the proxy backup, whichever spelling wrote it (newest first)</summary>
    static RegistryKey OpenBackup(bool writable)
    {
        var k = Registry.CurrentUser.OpenSubKey(BackupKey, writable);
        if (k != null) return k;
        foreach (var old in OldBackupKeys)
        {
            var o = Registry.CurrentUser.OpenSubKey(old, writable);
            if (o != null) return o;
        }
        return null;
    }

    static void DeleteBackups()
    {
        Registry.CurrentUser.DeleteSubKeyTree(BackupKey, false);
        foreach (var old in OldBackupKeys) Registry.CurrentUser.DeleteSubKeyTree(old, false);
    }

    static void Notify()
    {
        InternetSetOption(IntPtr.Zero, 39, IntPtr.Zero, 0);
        InternetSetOption(IntPtr.Zero, 37, IntPtr.Zero, 0);
    }

    static void SaveOriginal()
    {
        using var current = Registry.CurrentUser.OpenSubKey(Key, false);
        using (var existing = OpenBackup(false))
        {
            if (string.Equals(current?.GetValue("ProxyServer") as string, ProxyAddress, StringComparison.OrdinalIgnoreCase)
                && existing?.GetValue("Saved", 0) is int saved && saved == 1) return;
        }
        // Clear any backup left behind after the user changed proxy settings outside the app.
        DeleteBackups();
        using var backup = Registry.CurrentUser.CreateSubKey(BackupKey, true);
        if (backup == null) return;
        foreach (var name in Values)
        {
            var value = current?.GetValue(name, null, RegistryValueOptions.DoNotExpandEnvironmentNames);
            backup.SetValue("Has_" + name, value == null ? 0 : 1, RegistryValueKind.DWord);
            if (value != null)
            {
                var kind = current.GetValueKind(name);
                backup.SetValue("Kind_" + name, (int)kind, RegistryValueKind.DWord);
                backup.SetValue(name, value, kind);
            }
        }
        backup.SetValue("Saved", 1, RegistryValueKind.DWord);
        ProxyWatchdog.Log("saved the user's own proxy settings before switching ours on");
    }

    /// put the saved settings back. true = the proxy was ours and is the user's again.
    static bool RestoreOriginal(int port, string reason)
    {
        using var current = Registry.CurrentUser.OpenSubKey(Key, true);
        using var backup = OpenBackup(false);
        if (current == null || backup == null || backup.GetValue("Saved", 0) is not int saved || saved != 1) return false;
        // Only restore if our proxy is still configured. Avoid overwriting changes made by the user or another app.
        if (!IsOurs(current.GetValue("ProxyServer") as string, port)) return false;
        if (current.GetValue("ProxyEnable", 0) is int enabled && enabled == 0)
        {
            DeleteBackups();
            return false; // the user disabled the proxy while ÆNET was running
        }
        foreach (var name in Values)
        {
            if (backup.GetValue("Has_" + name, 0) is not int has || has == 0)
            {
                current.DeleteValue(name, false);
                continue;
            }
            var kind = (RegistryValueKind)(backup.GetValue("Kind_" + name, (int)RegistryValueKind.String) is int k ? k : (int)RegistryValueKind.String);
            current.SetValue(name, backup.GetValue(name), kind);
        }
        DeleteBackups();
        Notify();
        ProxyWatchdog.Log("system proxy restored to the user's own settings (" + reason + ")");
        return true;
    }

    /// kept for one commit so a caller that still uses the old pair compiles; the same two calls
    public static void Set(bool on, int port)
    {
        if (on) Enable(port, "legacy call");
        else Disable(port, "legacy call");
    }

    /// kept for the same reason
    public static void ResetIfOurs() => ResetIfOurs(Engine.Http);

    /// <summary>
    /// switch the system proxy on, but only for a port that really answers. A system proxy that
    /// points at a closed port breaks the internet in every app on the machine, so a start that
    /// never opened its port leaves Windows exactly as it was.
    /// </summary>
    public static bool Enable(int port, string reason)
    {
        try
        {
            if (!Listening(port, 500))
            {
                ProxyWatchdog.Log("system proxy NOT switched on: nothing answers on " + Address(port) + " (" + reason + ")");
                return false;
            }
            SaveOriginal();
            using var k = Registry.CurrentUser.OpenSubKey(Key, true);
            if (k == null) return false;
            var already = IsOurs(k.GetValue("ProxyServer") as string, port)
                          && k.GetValue("ProxyEnable", 0) is int on && on == 1;
            k.SetValue("ProxyServer", Address(port));
            k.SetValue("ProxyEnable", 1, RegistryValueKind.DWord);
            Notify();
            if (!already) ProxyWatchdog.Log("system proxy on " + Address(port) + " (" + reason + ")");
            return true;
        }
        catch (Exception e)
        {
            ProxyWatchdog.Log("system proxy could not be switched on: " + e.Message);
            return false;
        }
    }

    /// <summary>switch it off and put the user's settings back. Safe to call as often as you like.</summary>
    public static void Disable(int port, string reason)
    {
        try
        {
            if (RestoreOriginal(port, reason)) return;
            // no backup (an old build, or a key that is gone): only turn off the proxy that points at us
            using var current = Registry.CurrentUser.OpenSubKey(Key, true);
            if (current == null) return;
            if (!IsOurs(current.GetValue("ProxyServer") as string, port)) return;
            if (current.GetValue("ProxyEnable", 0) is int on && on == 0) return;
            current.SetValue("ProxyEnable", 0, RegistryValueKind.DWord);
            Notify();
            ProxyWatchdog.Log("system proxy off (" + reason + ")");
        }
        catch (Exception e)
        {
            ProxyWatchdog.Log("system proxy could not be switched off: " + e.Message);
        }
    }

    /// Restore saved user settings after a crash. For old app versions that did not save a backup,
    /// disable only the stale proxy that points at our local port.
    public static void ResetIfOurs(int port)
    {
        try
        {
            using var current = Registry.CurrentUser.OpenSubKey(Key, true);
            using var backup = OpenBackup(false);
            if (current == null) return;
            if (!IsOurs(current.GetValue("ProxyServer") as string, port)) return;
            if (backup?.GetValue("Saved", 0) is int saved && saved == 1)
            {
                RestoreOriginal(port, "left behind by the last run");
                return;
            }
            if (current.GetValue("ProxyEnable", 0) is int on && on == 0) return;
            current.SetValue("ProxyEnable", 0, RegistryValueKind.DWord);
            Notify();
            ProxyWatchdog.Log("turned off a proxy left behind by the last run");
        }
        catch { }
    }
}

public static class Engine
{
    public const int Socks = 10808;
    public const int Http = 10809;
    /// what the window says when the engine started but never opened its http port
    public const string PortNotReady = "the engine started but never opened port 10809, so the system proxy was left off";
    static Process proc;

    public static string LogPath => System.IO.Path.Combine(Store.Dir, "core.log");

    static string ExePath()
    {
        foreach (var c in new[]
        {
            System.IO.Path.Combine(AppContext.BaseDirectory, "xray", "xray.exe"),
            System.IO.Path.Combine(AppContext.BaseDirectory, "xray.exe")
        })
            if (File.Exists(c)) return c;
        throw new FileNotFoundException("xray.exe not found. Put it in the xray folder next to AENET.exe");
    }

    /// info level log records every host you open, so it is OFF unless the last attempt failed with no clear reason
    public static volatile bool Verbose;
    public const string Generic = "no answer through the tunnel";

    public static bool Running => proc != null && !proc.HasExited;

    public static string Resolve(string host)
    {
        if (IPAddress.TryParse(host, out _)) return null;
        try
        {
            var a = Dns.GetHostAddresses(host);
            return (a.FirstOrDefault(x => x.AddressFamily == AddressFamily.InterNetwork) ?? a.FirstOrDefault())?.ToString();
        }
        catch { return null; }
    }

    public static void Start(Server orig, int level = 0)
    {
        Stop();
        // compat levels for TLS servers: 1 = alpn http/1.1 only, 2 = also no uTLS fingerprint
        var s = orig.Copy();
        if (s.Security == "tls" && level >= 1) s.Alpn = "http/1.1";
        if (s.Security == "tls" && level >= 2) s.Fp = "";
        var cfg = System.IO.Path.Combine(Store.Dir, "config.json");
        File.WriteAllText(cfg, ConfigBuilder.Full(s, Resolve(s.Address), Socks, Http, LogPath.Replace('\\', '/'), Verbose ? "info" : "warning"));
        try { File.WriteAllText(LogPath, ""); } catch { }
        KillStrays();
        lock (OutLock) Out.Clear();
        proc = Process.Start(new ProcessStartInfo
        {
            FileName = ExePath(),
            Arguments = $"run -c \"{cfg}\"",
            UseShellExecute = false,
            CreateNoWindow = true,
            RedirectStandardOutput = true,
            RedirectStandardError = true,
            WorkingDirectory = System.IO.Path.GetDirectoryName(ExePath())
        });
        ChildJob.Assign(proc);
        DataReceivedEventHandler grab = (o, e) =>
        {
            if (e.Data == null) return;
            lock (OutLock) { if (Out.Length < 6000) Out.AppendLine(e.Data); }
        };
        proc.OutputDataReceived += grab;
        proc.ErrorDataReceived += grab;
        proc.BeginOutputReadLine();
        proc.BeginErrorReadLine();
    }

    static readonly System.Text.StringBuilder Out = new System.Text.StringBuilder();
    static readonly object OutLock = new object();

    /// <summary>pids of the delay-test copies running right now: KillStrays must not take them for strays</summary>
    static readonly HashSet<int> testPids = new HashSet<int>();

    /// an old xray left from a test (or a crash) keeps the ports busy and makes the new one exit silently
    public static void KillStrays()
    {
        string mine;
        try { mine = ExePath(); } catch { return; }
        foreach (var p in Process.GetProcessesByName("xray"))
        {
            try
            {
                // a delay test is the same exe: killing it would fail every measurement in flight
                lock (testPids) if (testPids.Contains(p.Id)) continue;
                if (string.Equals(p.MainModule.FileName, mine, StringComparison.OrdinalIgnoreCase))
                {
                    p.Kill();
                    p.WaitForExit(1500);
                }
            }
            catch { }
        }
    }

    static string EngineOutput()
    {
        lock (OutLock)
        {
            var l = Out.ToString().Split('\n').Select(x => x.Trim()).Where(x => x.Length > 0).LastOrDefault();
            return l == null ? "" : (l.Length > 200 ? l.Substring(l.Length - 200) : l);
        }
    }

    public static void Stop()
    {
        try
        {
            if (proc != null && !proc.HasExited) { proc.Kill(); proc.WaitForExit(2000); }
        }
        catch { }
        proc = null;
        try { File.Delete(LogPath); } catch { }
    }

    /// real test through the tunnel: two urls, one answer is enough
    public static async Task<bool> HealthAsync()
    {
        foreach (var url in new[] { "https://cp.cloudflare.com/generate_204", "https://www.gstatic.com/generate_204" })
        {
            try
            {
                using var h = new HttpClientHandler { Proxy = new WebProxy($"http://127.0.0.1:{Http}"), UseProxy = true };
                using var c = new HttpClient(h) { Timeout = TimeSpan.FromSeconds(5) };
                using var r = await c.GetAsync(url);
                if ((int)r.StatusCode == 204) return true;
            }
            catch { }
        }
        return false;
    }

    public static async Task<int> TcpPingAsync(string host, int port, int timeoutMs = 4000)
    {
        try
        {
            using var c = new TcpClient();
            var sw = Stopwatch.StartNew();
            var t = c.ConnectAsync(host, port);
            if (await Task.WhenAny(t, Task.Delay(timeoutMs)) != t) return -1;
            await t;
            return (int)sw.ElapsedMilliseconds;
        }
        catch { return -1; }
    }

    public static bool IsCertProblem(string why) =>
        why != null && (why.IndexOf("certificate", StringComparison.OrdinalIgnoreCase) >= 0 || why.IndexOf("x509", StringComparison.OrdinalIgnoreCase) >= 0);

    /// Paste-and-go: when the normal certificate check would refuse the server (fake SNI, expired, unknown issuer)
    /// pin the certificate it really presents. force = the tunnel just failed on the certificate, so re-pin a renewed one.
    /// true = the server changed and must be saved. Never throws.
    public static async Task<bool> EnsurePinAsync(Server s, bool force)
    {
        if (s.Security != "tls" || !s.AutoPin || s.Vcn.Length > 0) return false;
        if (!force && s.Pin.Length > 0) return false;
        try
        {
            var ip = await Task.Run(() => Resolve(s.Address));
            var info = await CertFetcher.FetchAsync(ip ?? s.Address, s.Port, s.Sni.Length > 0 ? s.Sni : s.Address);
            var known = ConfigBuilder.NormalizePin(s.Pin).Split(new[] { ',' }, StringSplitOptions.RemoveEmptyEntries);
            if ((force || info.Bad) && !known.Contains(info.Hash))
            {
                s.Pin = info.Hash;
                return true;
            }
        }
        catch { }
        return false;
    }

    // one xray copy per slot, and never more than three: six copies on a 4 GB machine means swap and a
    // window that stops answering while a ping-all runs (net48 has no Math.Clamp)
    static readonly SemaphoreSlim Slots = new SemaphoreSlim(Math.Min(3, Math.Max(1, Environment.ProcessorCount / 2)));

    static int FreePort()
    {
        var l = new TcpListener(IPAddress.Loopback, 0);
        l.Start();
        int p = ((IPEndPoint)l.LocalEndpoint).Port;
        l.Stop();
        return p;
    }

    /// real delay through the proxy: a private xray on free ports, one 204 request through it, then it is stopped.
    /// -1 = no answer, -2 = xray.exe is missing (caller falls back to a plain TCP test)
    public static async Task<int> RealDelayAsync(Server src)
    {
        string exe;
        try { exe = ExePath(); } catch { return -2; }
        // cheap pass first: a server that does not answer on its own port cannot give a real delay, and
        // this keeps a ping-all on twenty servers from starting an xray copy for every dead one
        var udp = src.Network == "kcp" || src.Network == "quic" || src.Network == "xhttp";
        if (!udp && await TcpPingAsync(src.Address, src.Port, 1500) < 0) return -1;
        await Slots.WaitAsync();
        Process p = null;
        var cfg = System.IO.Path.Combine(System.IO.Path.GetTempPath(), "aenet-" + Guid.NewGuid().ToString("N") + ".json");
        try
        {
            await EnsurePinAsync(src, false);
            var ip = await Task.Run(() => Resolve(src.Address));
            int socks = FreePort(), http = FreePort();
            while (http == socks) http = FreePort();
            File.WriteAllText(cfg, ConfigBuilder.Full(src, ip, socks, http, "", "none"));
            p = Process.Start(new ProcessStartInfo
            {
                FileName = exe,
                Arguments = $"run -c \"{cfg}\"",
                UseShellExecute = false,
                CreateNoWindow = true,
                WorkingDirectory = System.IO.Path.GetDirectoryName(exe)
            });
            ChildJob.Assign(p);
            lock (testPids) testPids.Add(p.Id);
            var up = false;
            for (int i = 0; i < 40 && !p.HasExited; i++)
            {
                try
                {
                    using var t = new TcpClient();
                    var c = t.ConnectAsync("127.0.0.1", http);
                    if (await Task.WhenAny(c, Task.Delay(200)) == c && t.Connected) { up = true; break; }
                }
                catch { }
                await Task.Delay(100);
            }
            if (!up) return -1;
            var budget = Stopwatch.StartNew(); // 3 seconds for the request
            foreach (var url in new[] { "https://cp.cloudflare.com/generate_204" })
            {
                var left = TimeSpan.FromSeconds(3) - budget.Elapsed;
                if (left <= TimeSpan.Zero) break;
                try
                {
                    using var h = new HttpClientHandler { Proxy = new WebProxy($"http://127.0.0.1:{http}"), UseProxy = true };
                    using var c = new HttpClient(h) { Timeout = left };
                    var sw = Stopwatch.StartNew();
                    using var r = await c.GetAsync(url);
                    if ((int)r.StatusCode == 204) return (int)sw.ElapsedMilliseconds;
                }
                catch { }
            }
            return -1;
        }
        catch { return -1; }
        finally
        {
            try { if (p != null) { lock (testPids) testPids.Remove(p.Id); if (!p.HasExited) { p.Kill(); p.WaitForExit(1500); } } } catch { }
            try { File.Delete(cfg); } catch { }
            Slots.Release();
        }
    }

    /// explain WHY it fails instead of just saying it failed
    public static async Task<string> DiagnoseAsync(Server s)
    {
        if (!Running)
        {
            var o = EngineOutput();
            return o.Length > 0 ? "engine stopped: " + o : "engine stopped right after start (port 10808 or 10809 busy or bad config)";
        }
        if (await TcpPingAsync(s.Address, s.Port) < 0) return "cannot reach the server (blocked or down)";
        if (s.Security == "tls" && s.Pin.Length == 0)
        {
            try
            {
                var c = await CertFetcher.FetchAsync(s.Address, s.Port, s.Sni.Length > 0 ? s.Sni : s.Address);
                if (c.NotAfter < DateTime.Now)
                    return $"server certificate expired on {c.NotAfter:yyyy-MM-dd}. Ask your provider or tick Pin the server certificate in Edit";
            }
            catch { }
        }
        try
        {
            string[] lines;
            using (var fs = new FileStream(LogPath, FileMode.Open, FileAccess.Read, FileShare.ReadWrite | FileShare.Delete))
            using (var sr = new StreamReader(fs))
                lines = sr.ReadToEnd().Split('\n');
            var tail = lines.Skip(Math.Max(0, lines.Length - 80)).ToList();
            var bad = tail.LastOrDefault(l => l.Contains("failed to process outbound"))
                      ?? tail.LastOrDefault(l => l.IndexOf("failed", StringComparison.OrdinalIgnoreCase) >= 0);
            if (bad != null)
            {
                if (bad.Contains("certificate has expired")) return "server certificate is expired. Tick Pin the server certificate in Edit";
                if (bad.Contains("x509")) return "server certificate problem. Tick Pin the server certificate in Edit";
                if (bad.Contains("closed pipe") || bad.Contains("EOF") || bad.Contains("reset"))
                    return "server closed the connection (wrong TLS settings or account problem)";
                bad = bad.Trim();
                return bad.Length > 200 ? bad.Substring(bad.Length - 200) : bad;
            }
        }
        catch { }
        return Generic;
    }
}

public class CertInfo
{
    public string Hash, Subject, Issuer;
    public DateTime NotAfter;
    public bool Trusted = true, NameMatches = true;
    public bool Expired => NotAfter < DateTime.Now;
    /// the normal check would refuse this certificate (unknown issuer, wrong name for the SNI, expired)
    public bool Bad => !Trusted || !NameMatches || Expired;
    public CertInfo(string h, string s, string i, DateTime n) { Hash = h; Subject = s; Issuer = i; NotAfter = n; }
}

public static class CertFetcher
{
    public static async Task<CertInfo> FetchAsync(string host, int port, string sni)
    {
        using var c = new TcpClient();
        var conn = c.ConnectAsync(host, port);
        if (await Task.WhenAny(conn, Task.Delay(5000)) != conn) throw new TimeoutException("server did not answer");
        await conn;
        var errors = SslPolicyErrors.None;
        using var ssl = new SslStream(c.GetStream(), false, (a, b, ch, e) => { errors = e; return true; });
        var auth = ssl.AuthenticateAsClientAsync(sni);
        if (await Task.WhenAny(auth, Task.Delay(5000)) != auth) throw new TimeoutException("TLS handshake timed out");
        await auth;
        var cert = new X509Certificate2(ssl.RemoteCertificate);
        using var sha = SHA256.Create();
        var hash = BitConverter.ToString(sha.ComputeHash(cert.RawData)).Replace("-", "").ToLowerInvariant();
        return new CertInfo(hash, cert.Subject, cert.Issuer, cert.NotAfter)
        {
            Trusted = (errors & (SslPolicyErrors.RemoteCertificateChainErrors | SslPolicyErrors.RemoteCertificateNotAvailable)) == 0,
            NameMatches = (errors & SslPolicyErrors.RemoteCertificateNameMismatch) == 0
        };
    }
}

/// keeps the tunnel alive: health check and restart of the selected server only
public sealed class Guard
{
    public event Action<string, string, string> Changed; // state, detail, error
    public event Action<Server> Pinned;                  // a certificate was pinned: the server must be saved
    readonly object gate = new object();
    readonly object pingGate = new object();
    CancellationTokenSource cts;
    // the latest ping the UI knows per server (null = unmeasured / measuring / failed).
    // The UI pushes a fresh copy on every measurement and list change, so failover
    // never acts on a value the list no longer shows, and never invents one.
    Dictionary<Server, int?> pings = new Dictionary<Server, int?>();

    public void UpdatePings(IDictionary<Server, int?> snapshot)
    {
        lock (pingGate)
            pings = snapshot == null
                ? new Dictionary<Server, int?>()
                : new Dictionary<Server, int?>(snapshot);
    }

    Dictionary<Server, int?> PingSnapshot()
    {
        lock (pingGate) return new Dictionary<Server, int?>(pings);
    }

    public void Start(List<Server> list, int idx, IDictionary<Server, int?> pingSnapshot = null)
    {
        CancellationToken ct;
        lock (gate)
        {
            if (cts != null) cts.Cancel();
            Engine.Stop();
            // the engine we just killed had the port: Windows must not be left pointing at it
            SystemProxy.Disable(Engine.Http, "restarting the engine");
            cts = new CancellationTokenSource();
            ct = cts.Token;
        }
        UpdatePings(pingSnapshot);
        _ = Task.Run(() => Loop(list, idx, ct));
    }

    public void Stop()
    {
        lock (gate)
        {
            if (cts != null) cts.Cancel();
            Engine.Stop();
            SystemProxy.Disable(Engine.Http, "stopped by the user");
        }
        Changed?.Invoke("Disconnected", "", ""); // never raised while holding the lock (UI thread could deadlock)
    }

    /// start the engine, wait for it to answer on its port, and only then point Windows at it.
    /// false = nothing is left running and the system proxy was not switched on.
    async Task<bool> LaunchAsync(Server s, int level, CancellationToken ct)
    {
        lock (gate)
        {
            if (ct.IsCancellationRequested) return false;
            Engine.Start(s, level);
        }
        var up = await SystemProxy.WaitListeningAsync(Engine.Http, 15000, ct);
        if (ct.IsCancellationRequested)
        {
            lock (gate) Engine.Stop();
            return false;
        }
        if (!up)
        {
            lock (gate) Engine.Stop();
            ProxyWatchdog.Log("the engine never opened 127.0.0.1:" + Engine.Http + "; the system proxy was left alone");
            return false;
        }
        lock (gate)
        {
            if (ct.IsCancellationRequested) { Engine.Stop(); return false; }
            SystemProxy.Enable(Engine.Http, "the engine is listening");
        }
        return true;
    }

    /// runs between health checks: null = 25 seconds passed with the engine alive and listening,
    /// otherwise the reason it is gone, so the caller turns the proxy off in the same second
    async Task<string> WatchAsync(CancellationToken ct)
    {
        for (int i = 0; i < 25; i++)
        {
            try { await Task.Delay(1000, ct); }
            catch (OperationCanceledException) { return null; }
            if (ct.IsCancellationRequested) return null;
            if (!Engine.Running) return "engine stopped";
            // the process can be alive with its port gone (a crash inside xray, a listener that died)
            if (i % 2 == 1 && !SystemProxy.Listening(Engine.Http, 250)) return "the engine stopped answering on port " + Engine.Http;
        }
        return null;
    }

    async Task Loop(List<Server> list, int idx, CancellationToken ct)
    {
        int level = 0;
        bool connected = false;
        string note = "";
        try
        {
            while (!ct.IsCancellationRequested)
            {
                var s = list[idx];
                Changed?.Invoke("Connecting", level > 0 ? $"{s.Name} (compat TLS {level})" : s.Name, note);
                note = "";
                if (await Engine.EnsurePinAsync(s, false)) Pinned?.Invoke(s);
                if (ct.IsCancellationRequested) return;
                var label = level > 0 ? $"{s.Name} (compat TLS {level})" : s.Name;
                if (!await LaunchAsync(s, level, ct))
                {
                    if (ct.IsCancellationRequested) return;
                    // nothing answers on 10809: a proxy from an earlier connection must not stay on
                    SystemProxy.Disable(Engine.Http, "the engine did not open its port");
                    Changed?.Invoke(connected ? "Retrying" : "Connecting", label, Engine.PortNotReady);
                    await Task.Delay(4000, ct);
                    continue;
                }
                await Task.Delay(2000, ct);
                while (!ct.IsCancellationRequested)
                {
                    bool ok = Engine.Running && await Engine.HealthAsync();
                    if (ct.IsCancellationRequested) return;
                    if (ok)
                    {
                        connected = true;
                        Engine.Verbose = false;
                        Changed?.Invoke("Connected", label, "");
                        // the health check is every 25 s; watch the engine itself in between so a dead
                        // engine turns the system proxy off the moment it dies, not 25 s later
                        var gone = await WatchAsync(ct);
                        if (ct.IsCancellationRequested) return;
                        if (gone == null) continue;
                        SystemProxy.Disable(Engine.Http, gone);
                        Changed?.Invoke("Retrying", label, gone);
                        break;
                    }
                    if (!Engine.Running)
                    {
                        // the engine is gone: Windows must stop using our proxy before anything else
                        SystemProxy.Disable(Engine.Http, "engine stopped");
                        Changed?.Invoke(connected ? "Retrying" : "Connecting", label, "engine stopped");
                        break;
                    }
                    var why = await Engine.DiagnoseAsync(s);
                    if (Engine.IsCertProblem(why) && await Engine.EnsurePinAsync(s, true))
                    {
                        Pinned?.Invoke(s);
                        note = "server certificate changed, pinned the new one";
                        break;
                    }
                    if (why == Engine.Generic) Engine.Verbose = true; // next restart logs more detail
                    if (!connected && s.Security == "tls" && level < 2)
                    {
                        level++;
                        note = $"retrying with compatible TLS {level} of 2. Last error: {why}";
                        break;
                    }
                    Changed?.Invoke(connected ? "Retrying" : "Connecting", label, why);
                    if (!Engine.Running) break;
                    await Task.Delay(6000, ct);
                }
            }
        }
        catch (OperationCanceledException) { }
        catch (Exception e)
        {
            lock (gate)
            {
                if (!ct.IsCancellationRequested)
                {
                    Engine.Stop();
                    SystemProxy.Disable(Engine.Http, "guard error: " + e.Message);
                }
            }
            if (!ct.IsCancellationRequested) Changed?.Invoke("Disconnected", "", e.Message);
        }
    }
}
