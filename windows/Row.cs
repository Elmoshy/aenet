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
    static readonly Dictionary<string, string[]> Flags = new()
    {
        ["DE"] = new[] { "#000000", "#DD0000", "#FFCE00" },
        ["NL"] = new[] { "#AE1C28", "#FFFFFF", "#21468B" },
        ["FR"] = new[] { "#002395", "#FFFFFF", "#ED2939" },
        ["SE"] = new[] { "#006AA7", "#FECC02" },
        ["ES"] = new[] { "#AA151B", "#F1BF00", "#AA151B" },
        ["BG"] = new[] { "#FFFFFF", "#00966E", "#D62612" },
    };

    public Server S { get; }
    public Row(Server s) { S = s; Recompute(); }

    string title = "";
    string code = "";
    Brush brush = Brushes.Transparent;

    public string Title => title;
    /// two letter country code taken from the flag emoji at the start of the name, empty when there is none
    public string CountryCode => code;
    public Brush CountryBrush => brush;
    public Visibility ChipVisibility => code.Length > 0 ? Visibility.Visible : Visibility.Collapsed;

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
        brush = Chip(code);
    }

    static Brush Chip(string code)
    {
        var g = new LinearGradientBrush { StartPoint = new Point(0, 0), EndPoint = new Point(1, 0) };
        if (code.Length == 2 && Flags.TryGetValue(code, out var cols) && cols.Length > 0)
        {
            double band = 1.0 / cols.Length;
            for (int i = 0; i < cols.Length; i++)
            {
                var c = Dim(cols[i]);
                g.GradientStops.Add(new GradientStop(c, i * band));
                g.GradientStops.Add(new GradientStop(c, (i + 1) * band));
            }
        }
        else g.GradientStops.Add(new GradientStop(Color.FromRgb(0x16, 0x16, 0x16), 0));
        g.Freeze();
        return g;
    }

    // the chip has to stay dark to sit inside the black window
    static Color Dim(string hex)
    {
        var c = (Color)ColorConverter.ConvertFromString(hex);
        const double k = 0.42;
        return Color.FromRgb((byte)(c.R * k), (byte)(c.G * k), (byte)(c.B * k));
    }
}
