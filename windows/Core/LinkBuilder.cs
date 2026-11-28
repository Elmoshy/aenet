using System.Text;
using System.Text.Json.Nodes;

namespace BatV2;

/// Server -> share link. The reverse of LinkParser, so a shared link imports back into the same server.
public static class LinkBuilder
{
    public static string Build(Server s)
    {
        switch (s.Protocol)
        {
            case "vless":
            case "trojan": return UriStyle(s);
            case "vmess": return VMess(s);
            case "ss": return Ss(s);
            default: throw new FormatException($"unsupported protocol '{s.Protocol}'");
        }
    }

    static string E(string v) => Uri.EscapeDataString(v ?? "");

    static string HostPort(Server s) => (s.Address.Contains(":") ? "[" + s.Address + "]" : s.Address) + ":" + s.Port;

    static string UriStyle(Server s)
    {
        var q = new List<string>();
        void Add(string k, string v) { if (!string.IsNullOrWhiteSpace(v)) q.Add(k + "=" + E(v)); }
        Add("type", s.Network);
        Add("security", s.Security);
        if (s.Protocol == "vless") Add("encryption", string.IsNullOrEmpty(s.Encryption) ? "none" : s.Encryption);
        Add("flow", s.Flow);
        if (s.HeaderType != "none") Add("headerType", s.HeaderType);
        Add("host", s.Host);
        Add(s.Network == "grpc" ? "serviceName" : "path", s.Path);
        Add("mode", s.Mode);
        if (s.Security == "tls" || s.Security == "reality") { Add("sni", s.Sni); Add("fp", s.Fp); }
        if (s.Security == "tls") { Add("alpn", s.Alpn); Add("pcs", s.Pin); Add("vcn", s.Vcn); }
        if (s.Security == "reality") { Add("pbk", s.Pbk); Add("sid", s.Sid); Add("spx", s.Spx); }
        if (s.Fragment) Add("fragment", "1");
        return $"{s.Protocol}://{E(s.Secret)}@{HostPort(s)}?{string.Join("&", q)}#{E(s.Name)}";
    }

    static string VMess(Server s)
    {
        var j = new JsonObject
        {
            ["v"] = "2", ["ps"] = s.Name, ["add"] = s.Address, ["port"] = s.Port.ToString(), ["id"] = s.Secret,
            ["aid"] = s.AlterId.ToString(), ["scy"] = string.IsNullOrEmpty(s.Method) ? "auto" : s.Method, ["net"] = s.Network,
            ["type"] = string.IsNullOrEmpty(s.HeaderType) ? "none" : s.HeaderType, ["host"] = s.Host, ["path"] = s.Path,
            ["tls"] = s.Security == "tls" ? "tls" : "", ["sni"] = s.Sni, ["alpn"] = s.Alpn, ["fp"] = s.Fp
        };
        return "vmess://" + Convert.ToBase64String(Encoding.UTF8.GetBytes(j.ToJsonString()));
    }

    static string Ss(Server s)
    {
        var cred = Convert.ToBase64String(Encoding.UTF8.GetBytes(s.Method + ":" + s.Secret)).TrimEnd('=').Replace('+', '-').Replace('/', '_');
        return $"ss://{cred}@{HostPort(s)}#{E(s.Name)}";
    }
}
