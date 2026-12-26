using System.IO;
using System.Text.Json;
using System.Text.Json.Serialization;

namespace BatV2;

/// One server, every editable field. Protocol: vless | vmess | trojan | ss
public class Server
{
    public string Name { get; set; } = "Server";
    public string Protocol { get; set; } = "trojan";
    public string Address { get; set; } = "";
    public int Port { get; set; } = 443;
    /// password (trojan/ss) or uuid (vless/vmess)
    public string Secret { get; set; } = "";
    public string Method { get; set; } = "";
    public string Flow { get; set; } = "";
    public string Encryption { get; set; } = "none";
    public int AlterId { get; set; }
    public string Network { get; set; } = "tcp";
    public string HeaderType { get; set; } = "none";
    public string Host { get; set; } = "";
    public string Path { get; set; } = "";
    public string Mode { get; set; } = "";
    public string Security { get; set; } = "none";
    public string Sni { get; set; } = "";
    public string Fp { get; set; } = "chrome";
    public string Alpn { get; set; } = "";
    /// pinned certificate sha256 (hex), comma separated
    public string Pin { get; set; } = "";
    public string Vcn { get; set; } = "";
    public string Pbk { get; set; } = "";
    public string Sid { get; set; } = "";
    public string Spx { get; set; } = "";
    public bool Fragment { get; set; }
    /// pin the certificate the server really presents when the normal check fails (fake SNI, expired, unknown issuer). On by default
    public bool AutoPin { get; set; } = true;
    /// old setting, no longer used (new Xray removed allowInsecure): never read from or written to the file
    [JsonIgnore] public bool AllowInsecure { get; set; }
    public string Sub { get; set; } = "";
    public bool Favorite { get; set; } = false;

    public Server Copy() => (Server)MemberwiseClone();

    public bool SameAs(Server o) =>
        Protocol == o.Protocol && Address == o.Address && Port == o.Port && Secret == o.Secret;
}

public static class Store
{
    // snake_case keeps the file compatible with the Rust command line version
    static readonly JsonSerializerOptions Opt = new()
    {
        PropertyNamingPolicy = JsonNamingPolicy.SnakeCaseLower,
        WriteIndented = true
    };

    public static string Dir
    {
        get
        {
            var d = System.IO.Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "AENET");
            var old = System.IO.Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "BatV2");
            // first run after the rename: bring the saved servers over, keep the old folder as a backup
            if (!Directory.Exists(d) && Directory.Exists(old))
            {
                var tmp = d + ".migrating";
                Directory.CreateDirectory(tmp);
                foreach (var f in Directory.GetFiles(old)) File.Copy(f, System.IO.Path.Combine(tmp, System.IO.Path.GetFileName(f)), true);
                Directory.Move(tmp, d);
            }
            Directory.CreateDirectory(d);
            return d;
        }
    }

    static string File_ => System.IO.Path.Combine(Dir, "servers.json");
    static string BackupFile => File_ + ".bak";
    static string SelFile => System.IO.Path.Combine(Dir, "selected.txt");

    static List<Server> ReadFile(string path) =>
        JsonSerializer.Deserialize<List<Server>>(File.ReadAllText(path), Opt) ?? new();

    /// servers saved before automatic pinning became the default get it once; later choices are kept
    public static List<Server> Load()
    {
        var list = LoadRaw();
        var mark = System.IO.Path.Combine(Dir, "autopin-default.done");
        if (!File.Exists(mark))
        {
            foreach (var s in list) s.AutoPin = true;
            if (list.Count > 0) Save(list);
            try { File.WriteAllText(mark, "1"); } catch { }
        }
        return list;
    }

    static List<Server> LoadRaw()
    {
        try { return ReadFile(File_); }
        catch
        {
            try { return ReadFile(BackupFile); }
            catch { return new(); }
        }
    }

    public static void Save(IEnumerable<Server> list)
    {
        var temp = File_ + ".tmp";
        try
        {
            var json = JsonSerializer.Serialize(list.ToList(), Opt);
            File.WriteAllText(temp, json);
            if (File.Exists(File_))
            {
                if (File.Exists(BackupFile)) File.Delete(BackupFile);
                File.Replace(temp, File_, BackupFile, true);
            }
            else File.Move(temp, File_);
        }
        catch
        {
            try { if (File.Exists(temp)) File.Delete(temp); } catch { }
        }
    }

    public static int LoadSelected()
    {
        try { return int.Parse(File.ReadAllText(SelFile).Trim()); } catch { return 0; }
    }

    public static void SaveSelected(int i)
    {
        try { File.WriteAllText(SelFile, i.ToString()); } catch { }
    }
}
