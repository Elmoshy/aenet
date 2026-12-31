using System.Collections.Generic;
using System.ComponentModel;
using System.Windows;
using System.Windows.Media;

namespace BatV2;

public class Row : INotifyPropertyChanged
{
    static Brush B(string hex) { var b = (SolidColorBrush)new BrushConverter().ConvertFromString(hex); b.Freeze(); return b; }
    static readonly Brush Ok = B("#2ECC71"), Grey = B("#8A8A8A"), Err = B("#FF5252"), Warn = B("#FFB300"), White = B("#FFFFFF");
    static readonly Brush OkBg = B("#07170D"), OkLine = B("#1E4D30"), WarnBg = B("#1A1405"), WarnLine = B("#4D3A00"),
        PlainBg = B("#0B0B0B"), PlainLine = B("#262626"), PlainFg = B("#BDBDBD");

    // Windows has no flag emoji, so a node named "🇩🇪Elmoshy-41Mbps" would show "DE" as two letters.
    // Instead the pair is taken off the name and drawn as a small chip in the country's own colours.
    sealed class Flag
    {
        public readonly string[] Bands;
        public readonly bool Vertical;
        public readonly string Canton;
        public Flag(string bands, bool vertical = false, string canton = null)
        {
            Bands = bands.Split(' ');
            Vertical = vertical;
            Canton = canton;
        }
    }

    static readonly Dictionary<string, Flag> Flags = new()
    {
        ["IE"] = new Flag("169B62 FFFFFF FF883E", true),
        ["DE"] = new Flag("000000 DD0000 FFCE00"),
        ["FR"] = new Flag("002395 FFFFFF ED2939", true),
        ["NL"] = new Flag("AE1C28 FFFFFF 21468B"),
        ["BE"] = new Flag("000000 FDDA24 EF3340", true),
        ["LU"] = new Flag("ED2939 FFFFFF 00A1DE"),
        ["AT"] = new Flag("ED2939 FFFFFF ED2939"),
        ["IT"] = new Flag("008C45 F4F5F0 CD212A", true),
        ["ES"] = new Flag("AA151B F1BF00 AA151B"),
        ["PT"] = new Flag("046A38 DA291C", true),
        ["PL"] = new Flag("FFFFFF DC143C"),
        ["CZ"] = new Flag("FFFFFF D7141A"),
        ["SK"] = new Flag("FFFFFF 0B4EA2 EE1C25"),
        ["HU"] = new Flag("CE2939 FFFFFF 477050"),
        ["RO"] = new Flag("002B7F FCD116 CE1126", true),
        ["BG"] = new Flag("FFFFFF 00966E D62612"),
        ["GR"] = new Flag("0D5EAF FFFFFF 0D5EAF FFFFFF 0D5EAF"),
        ["SE"] = new Flag("006AA7 FECC02 006AA7"),
        ["NO"] = new Flag("BA0C2F FFFFFF 00205B FFFFFF BA0C2F"),
        ["DK"] = new Flag("C8102E FFFFFF C8102E"),
        ["FI"] = new Flag("FFFFFF 002F6C FFFFFF"),
        ["IS"] = new Flag("02529C FFFFFF DC1E35 FFFFFF 02529C"),
        ["EE"] = new Flag("0072CE 000000 FFFFFF"),
        ["LV"] = new Flag("9E3039 FFFFFF 9E3039"),
        ["LT"] = new Flag("FDB913 006A44 C1272D"),
        ["RU"] = new Flag("FFFFFF 0039A6 D52B1E"),
        ["UA"] = new Flag("0057B7 FFD700"),
        ["BY"] = new Flag("C8313E 4AA657"),
        ["MD"] = new Flag("003DA5 FFCC00 C8102E", true),
        ["RS"] = new Flag("C6363C 0C4076 FFFFFF"),
        ["HR"] = new Flag("FF0000 FFFFFF 171796"),
        ["SI"] = new Flag("FFFFFF 005DA4 EE1C25"),
        ["BA"] = new Flag("002F6C FECB00 002F6C"),
        ["AL"] = new Flag("E41E20"),
        ["TR"] = new Flag("E30A17"),
        ["CH"] = new Flag("FF0000 FFFFFF FF0000", true),
        ["GB"] = new Flag("012169 FFFFFF C8102E FFFFFF 012169"),
        ["US"] = new Flag("B22234 FFFFFF B22234 FFFFFF B22234", false, "3C3B6E"),
        ["CA"] = new Flag("D80621 FFFFFF D80621", true),
        ["MX"] = new Flag("006847 FFFFFF CE1126", true),
        ["BR"] = new Flag("009C3B FFD700 002776"),
        ["AR"] = new Flag("74ACDF FFFFFF 74ACDF"),
        ["CL"] = new Flag("FFFFFF D52B1E", false, "0039A6"),
        ["CO"] = new Flag("FCD116 003893 CE1126"),
        ["PE"] = new Flag("D91023 FFFFFF D91023", true),
        ["VE"] = new Flag("FFCC00 00247D CF142B"),
        ["EG"] = new Flag("CE1126 FFFFFF 000000"),
        ["MA"] = new Flag("C1272D"),
        ["NG"] = new Flag("008751 FFFFFF 008751", true),
        ["KE"] = new Flag("000000 BB0000 006600"),
        ["IL"] = new Flag("0038B8 FFFFFF 0038B8"),
        ["AE"] = new Flag("00732F FFFFFF 000000"),
        ["SA"] = new Flag("006C35"),
        ["QA"] = new Flag("8A1538 FFFFFF", true),
        ["KW"] = new Flag("007A3D FFFFFF CE1126"),
        ["JO"] = new Flag("000000 FFFFFF 007A3D"),
        ["LB"] = new Flag("EE161F FFFFFF EE161F"),
        ["IN"] = new Flag("FF9933 FFFFFF 138808"),
        ["PK"] = new Flag("01411C FFFFFF", true),
        ["BD"] = new Flag("006A4E F42A41"),
        ["TH"] = new Flag("A51931 F4F5F8 2D2A4A F4F5F8 A51931"),
        ["VN"] = new Flag("DA251D"),
        ["PH"] = new Flag("0038A8 CE1126"),
        ["ID"] = new Flag("CE1126 FFFFFF"),
        ["MY"] = new Flag("CC0001 FFFFFF CC0001 FFFFFF CC0001"),
        ["SG"] = new Flag("EF3340 FFFFFF"),
        ["JP"] = new Flag("FFFFFF BC002D"),
        ["KR"] = new Flag("FFFFFF CD2E3A"),
        ["CN"] = new Flag("DE2910"),
        ["HK"] = new Flag("DE2910"),
        ["TW"] = new Flag("FE0000"),
        ["AU"] = new Flag("012169"),
        ["NZ"] = new Flag("012169"),
        ["AM"] = new Flag("D90012 0033A0 F2A800"),
        ["GE"] = new Flag("FFFFFF FF0000 FFFFFF"),
        ["AZ"] = new Flag("0092BC E4002B 00AF66"),
        ["KZ"] = new Flag("00AFCA FEC50C"),
        ["UZ"] = new Flag("0099B5 FFFFFF 1EB53A"),
        ["MN"] = new Flag("C4272E 015197 C4272E", true),
        ["NP"] = new Flag("DC143C"),
        ["MM"] = new Flag("FECB00 34B233 EA2839"),
        ["KH"] = new Flag("032EA1 E00025 032EA1"),
        ["LA"] = new Flag("CE1126 002868 CE1126"),
        ["BT"] = new Flag("FF4E12 FFD520"),
        ["MV"] = new Flag("D21034 007E3A"),
        ["CY"] = new Flag("FFFFFF D57800"),
        ["MT"] = new Flag("FFFFFF CF142B", true),
        ["MC"] = new Flag("CE1126 FFFFFF"),
        ["AD"] = new Flag("10069F FEDD00 D50032", true),
        ["SM"] = new Flag("5EB6E4 FFFFFF"),
        ["LI"] = new Flag("002B7F CE1126"),
        ["VA"] = new Flag("FFE000 FFFFFF", true),
        ["CR"] = new Flag("002B7F FFFFFF CE1126 FFFFFF 002B7F"),
        ["PA"] = new Flag("FFFFFF D21034", true),
        ["CU"] = new Flag("002A8F FFFFFF CF142B"),
        ["DO"] = new Flag("002D62 FFFFFF CE1126"),
        ["GT"] = new Flag("4997D0 FFFFFF 4997D0", true),
        ["HN"] = new Flag("0073CF FFFFFF 0073CF"),
        ["SV"] = new Flag("0F47AF FFFFFF 0F47AF"),
        ["NI"] = new Flag("0067C6 FFFFFF 0067C6"),
        ["EC"] = new Flag("FFD100 034EA2 ED1C24"),
        ["BO"] = new Flag("D52B1E F9E300 007934"),
        ["PY"] = new Flag("D52B1E FFFFFF 0038A8"),
        ["UY"] = new Flag("FFFFFF 0038A8 FFFFFF 0038A8 FFFFFF"),
        ["GY"] = new Flag("009E49 FFFFFF CE1126"),
    };

    public Server S { get; }
    public Row(Server s) { S = s; Recompute(); }

    string title = "";
    string code = "";
    Brush brush = Brushes.Transparent;
    Brush canton;
    bool hasFlag;

    public string Title => title;
    /// two letter country code taken from the flag emoji at the start of the name, empty when there is none
    public string CountryCode => code;
    public Brush CountryBrush => brush;
    public Visibility ChipVisibility => code.Length > 0 ? Visibility.Visible : Visibility.Collapsed;
    public Visibility CountryTextVisibility => hasFlag ? Visibility.Collapsed : Visibility.Visible;
    public Visibility CantonVisibility => canton == null ? Visibility.Collapsed : Visibility.Visible;
    public Brush CantonBrush => canton ?? Brushes.Transparent;

    public string Detail => $"{S.Protocol.ToUpperInvariant()} · {S.Address}:{S.Port} · {S.Network}/{S.Security}" +
        (S.Fragment ? " · frag" : "");
    // card detail line, split like Android: protocol · host ellipsizes on the
    // left while the transport stays pinned on the right, even at 360 wide
    public string DetailLeft => $"{S.Protocol.ToUpperInvariant()} · {S.Address}:{S.Port}";
    /// the Android card splits the detail line into protocol, host:port and transport
    public string ProtocolUpper => S.Protocol.ToUpperInvariant();
    public string HostPort => $"{S.Address}:{S.Port}";
    public string Transport => $"{S.Network}/{S.Security}" + (S.Fragment ? " · frag" : "");
    public string FavoriteGlyph => S.Favorite ? "★" : "☆";
    public Brush FavoriteBrush => S.Favorite ? White : B("#6F6F6F");

    // Certificate state, display only. The connection always passes by the user's
    // setting; these strings never gate anything. TLS without a pin is shown as
    // unverified because the app does not verify it (allowInsecure by design).
    bool IsTls => S.Security == "tls";
    bool IsReality => S.Security == "reality";
    bool IsPinned => IsTls && S.Pin.Length > 0;
    // short badge on the card in both layouts; U·A = Unverified Allowed,
    // with the full wording in CertTooltip / CertLong, never hidden
    public string CertShort => IsReality ? "Reality" : IsPinned ? "Pinned cert" : IsTls ? "U\u00B7A" : "No TLS";
    public string CertLong => IsReality ? "REALITY · no certificate check" : IsPinned ? "Certificate pinned"
        : IsTls ? "Unverified certificate · allowed by your setting" : "No TLS certificate";
    // tiny badge under the ping in the connection panel; the full wording
    // lives in the tooltip so the state is shortened, never hidden
    public string CertBadge => IsReality ? "Reality" : IsPinned ? "Pinned" : IsTls ? "U\u00B7A" : "No TLS";
    public string CertTooltip => IsTls && !IsPinned
        ? "Unverified Allowed (U\u00B7A) \u2014 unverified certificate. The connection still passes by your setting; ÆNET shows the state but never blocks it."
        : CertLong + ". " + CertDescription;
    public string CertTitle => IsReality ? "REALITY" : IsPinned ? "Certificate pinned"
        : IsTls ? "Unverified certificate" : "No TLS certificate";
    public string CertDescription => IsReality
        ? $"{Title} uses REALITY, so there is no certificate to verify."
        : IsPinned ? $"{Title} is trusted by its pinned certificate."
        : IsTls ? $"{Title} could not be verified. The connection still passes — that is your setting, and ÆNET never blocks it."
        : $"{Title} does not use TLS, so there is no certificate to verify.";
    public Brush CertBrush => IsPinned ? Ok : IsTls ? Warn : PlainFg;
    /// the 7dp dot on the server card: green when the certificate is trusted, orange when it is not.
    /// Detailed wording stays in the tooltip and in Diagnostics, like Android.
    public Brush CertDotBrush => IsPinned ? Ok : Warn;
    public Visibility CertDotVisibility => IsTls ? Visibility.Visible : Visibility.Collapsed;

    bool live;
    public bool IsLive
    {
        get => live;
        set { if (live == value) return; live = value; N(nameof(LiveDotVisibility)); }
    }
    public Visibility LiveDotVisibility => live ? Visibility.Visible : Visibility.Collapsed;
    public Brush CertBg => IsPinned ? OkBg : IsTls ? WarnBg : PlainBg;
    public Brush CertBorder => IsPinned ? OkLine : IsTls ? WarnLine : PlainLine;

    public void Refresh()
    {
        Recompute();
        N(nameof(Title)); N(nameof(CountryCode)); N(nameof(CountryBrush)); N(nameof(ChipVisibility));
        N(nameof(Detail)); N(nameof(DetailLeft)); N(nameof(Transport));
        N(nameof(FavoriteGlyph)); N(nameof(FavoriteBrush));
        N(nameof(CertShort)); N(nameof(CertLong)); N(nameof(CertBadge)); N(nameof(CertTooltip));
        N(nameof(CertTitle)); N(nameof(CertDescription));
        N(nameof(CertBrush)); N(nameof(CertBg)); N(nameof(CertBorder));
        N(nameof(CertDotBrush)); N(nameof(CertDotVisibility)); N(nameof(LiveDotVisibility));
        N(nameof(ProtocolUpper)); N(nameof(HostPort));
    }

    string ping = "- ms";
    public string Ping { get => ping; set { ping = value; N(nameof(Ping)); N(nameof(PingMs)); N(nameof(PingBrush)); } }

    /// the measured delay, or null when unmeasured ("- ms"), still measuring ("...") or failed
    public int? PingMs =>
        ping.EndsWith(" ms") && int.TryParse(ping.Substring(0, ping.Length - 3), out var ms) ? (int?)ms : null;

    // a successful measurement is always green, however slow; only failure is red
    // and unmeasured / still measuring stays grey, never dressed up as a success
    public Brush PingBrush => ping == "fail" ? Err : PingMs.HasValue ? Ok : Grey;

    public event PropertyChangedEventHandler PropertyChanged;
    void N(string p) => PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(p));

    void Recompute()
    {
        var raw = (S.Name ?? "").TrimStart();
        code = "";
        title = raw;
        if (raw.Length >= 4 && char.IsSurrogatePair(raw, 0) && char.IsSurrogatePair(raw, 2))
        {
            int a = char.ConvertToUtf32(raw, 0), b = char.ConvertToUtf32(raw, 2);
            if (a >= 0x1F1E6 && a <= 0x1F1FF && b >= 0x1F1E6 && b <= 0x1F1FF)
            {
                code = new string(new[] { (char)('A' + a - 0x1F1E6), (char)('A' + b - 0x1F1E6) });
                title = raw.Substring(4).Trim();
                if (title.Length == 0) title = S.Address;
            }
        }
        if (code.Length == 0 && title.Length >= 3 && char.IsLetter(title[0]) && char.IsLetter(title[1])
            && (title[2] == ' ' || title[2] == '-' || title[2] == '_'))
        {
            var lead = title.Substring(0, 2).ToUpperInvariant();
            if (Flags.ContainsKey(lead))
            {
                code = lead;
                title = title.Substring(3).Trim();
                if (title.Length == 0) title = S.Address;
            }
        }
        brush = Chip(code, out hasFlag, out canton);
    }

    static Brush Chip(string code, out bool found, out Brush cantonBrush)
    {
        found = false;
        cantonBrush = null;
        var g = new LinearGradientBrush { StartPoint = new Point(0, 0), EndPoint = new Point(1, 0) };
        if (code.Length == 2 && Flags.TryGetValue(code, out var f) && f.Bands.Length > 0)
        {
            found = true;
            g.StartPoint = new Point(0, 0);
            g.EndPoint = f.Vertical ? new Point(1, 0) : new Point(0, 1);
            double band = 1.0 / f.Bands.Length;
            for (int i = 0; i < f.Bands.Length; i++)
            {
                var c = Tone(f.Bands[i]);
                g.GradientStops.Add(new GradientStop(c, i * band));
                g.GradientStops.Add(new GradientStop(c, (i + 1) * band));
            }
            if (f.Canton != null)
            {
                var cb = new SolidColorBrush(Tone(f.Canton));
                cb.Freeze();
                cantonBrush = cb;
            }
        }
        else g.GradientStops.Add(new GradientStop(Color.FromRgb(0x16, 0x16, 0x16), 0));
        g.Freeze();
        return g;
    }

    static Color Tone(string hex)
    {
        if (hex == null || hex.Length != 6) return Color.FromRgb(0x16, 0x16, 0x16);
        var c = (Color)ColorConverter.ConvertFromString("#" + hex);
        const double k = 0.88;
        return Color.FromRgb((byte)(c.R * k), (byte)(c.G * k), (byte)(c.B * k));
    }
}
