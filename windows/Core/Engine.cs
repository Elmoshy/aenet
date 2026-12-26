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
    }

    static void RestoreOriginal()
    {
        using var current = Registry.CurrentUser.OpenSubKey(Key, true);
        using var backup = OpenBackup(false);
        if (current == null || backup == null || backup.GetValue("Saved", 0) is not int saved || saved != 1) return;
        // Only restore if our proxy is still configured. Avoid overwriting changes made by the user or another app.
        if (!string.Equals(current.GetValue("ProxyServer") as string, ProxyAddress, StringComparison.OrdinalIgnoreCase)) return;
        if (current.GetValue("ProxyEnable", 0) is int enabled && enabled == 0)
        {
            DeleteBackups();
            return; // the user disabled the proxy while ÆNET was running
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
    }

    public static void Set(bool on, int port)
    {
        try
        {
            if (on) SaveOriginal();
            if (!on) { RestoreOriginal(); return; }
            using var k = Registry.CurrentUser.OpenSubKey(Key, true);
            if (k == null) return;
            k.SetValue("ProxyServer", $"127.0.0.1:{port}");
            k.SetValue("ProxyEnable", 1, RegistryValueKind.DWord);
            Notify();
        }
        catch { }
    }

    /// Restore saved user settings after a crash. For old app versions that did not save a backup,
    /// disable only the stale proxy that points at our local port.
    public static void ResetIfOurs()
    {
        try
        {
            using var current = Registry.CurrentUser.OpenSubKey(Key, true);
            using var backup = OpenBackup(false);
            if (!string.Equals(current?.GetValue("ProxyServer") as string, ProxyAddress, StringComparison.OrdinalIgnoreCase)) return;
            if (backup?.GetValue("Saved", 0) is int saved && saved == 1) RestoreOriginal();
            else
            {
                current.SetValue("ProxyEnable", 0, RegistryValueKind.DWord);
                Notify();
            }
        }
        catch { }
    }
}

public static class Engine
{
    public const int Socks = 10808;
    public const int Http = 10809;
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
            SystemProxy.Set(false, Engine.Http);
        }
        Changed?.Invoke("Disconnected", "", ""); // never raised while holding the lock (UI thread could deadlock)
    }

    /// start engine + system proxy atomically. false = someone pressed Stop meanwhile, nothing is left running
    bool Launch(Server s, int level, CancellationToken ct)
    {
        lock (gate)
        {
            if (ct.IsCancellationRequested) return false;
            Engine.Start(s, level);
            SystemProxy.Set(true, Engine.Http);
            return true;
        }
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
                if (!Launch(s, level, ct)) return;
                await Task.Delay(2000, ct);
                while (!ct.IsCancellationRequested)
                {
                    bool ok = Engine.Running && await Engine.HealthAsync();
                    if (ct.IsCancellationRequested) return;
                    var label = level > 0 ? $"{s.Name} (compat TLS {level})" : s.Name;
                    if (ok)
                    {
                        connected = true;
                        Engine.Verbose = false;
                        Changed?.Invoke("Connected", label, "");
                        await Task.Delay(25000, ct);
                        continue;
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
                    SystemProxy.Set(false, Engine.Http);
                }
            }
            if (!ct.IsCancellationRequested) Changed?.Invoke("Disconnected", "", e.Message);
        }
    }
}
