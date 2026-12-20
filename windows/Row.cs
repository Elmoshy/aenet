using System.Collections.Generic;
using System.ComponentModel;
using System.Windows;
using System.Windows.Media;

namespace BatV2;

public class Row : INotifyPropertyChanged
{
    static Brush B(string hex) { var b = (SolidColorBrush)new BrushConverter().ConvertFromString(hex); b.Freeze(); return b; }
    static readonly Brush Ok = B("#2ECC71"), Grey = B("#8A8A8A"), Err = B("#FF5252");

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
        (S.Pin.Length > 0 ? " · pinned" : "") + (S.Fragment ? " · frag" : "");
    public string FavoriteGlyph => S.Favorite ? "★" : "☆";
    public Brush FavoriteBrush => S.Favorite ? B("#FFD54F") : Grey;
    public void Refresh() { Recompute(); N(nameof(Title)); N(nameof(CountryCode)); N(nameof(CountryBrush)); N(nameof(ChipVisibility)); N(nameof(Detail)); N(nameof(FavoriteGlyph)); N(nameof(FavoriteBrush)); }

    string ping = "- ms";
    public string Ping { get => ping; set { ping = value; N(nameof(Ping)); N(nameof(PingBrush)); } }
    public Brush PingBrush => ping == "- ms" || ping == "..." ? Grey : ping.EndsWith(" ms") ? Ok : Err;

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
