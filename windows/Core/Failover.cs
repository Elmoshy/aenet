using System.Globalization;
using System.Text.RegularExpressions;

namespace BatV2;

/// Picks the server the Guard switches to when the connected one stops answering.
///
/// Preferred: the lowest known successful ping among the other servers whose name
/// advertises a speed over 30 Mbps (names look like "Elmoshy-41Mbps"). A server
/// with no measurement, a failed measurement, no speed in its name, or a speed of
/// 30 or less is never preferred, and neither is a server that already failed
/// since the last successful connection, so a stale ping cannot bounce the
/// tunnel straight back to a server that just died.
///
/// When nothing qualifies, the old behaviour is kept exactly: the next server in
/// the list, whatever its ping or speed, so failover always makes progress and
/// eventually retries every server instead of getting stuck.
public static class Failover
{
    public const double MinSpeedMbps = 30;

    // The number must sit right against its unit, so unrelated numbers in the name
    // (ports, server numbers, years) are not picked up: "DE-2 443" has no speed,
    // "DE-2-41Mbps" is 41. Decimals may use "." or "," ("41.5 Mbps", "41,5 Mbps").
    // The lookbehind rejects the tail of a longer number ("41.5.2Mbps" is a
    // version, not a speed) and the lookahead rejects longer words, so
    // "41 ميجابايت" (megabytes) and "41Mbpsx" do not count. A bare "41MB" is
    // deliberately not a speed: it is just as often a data cap.
    static readonly Regex SpeedInName = new Regex(
        @"(?<![0-9.,\u066B])(\d+(?:[.,\u066B]\d+)?)[\s_-]*(?:Mbps|Mbits|Mbit\s*/\s*s|Mbit|Mb\s*/\s*s|ميجا\s*بت|ميجابت|ميغا\s*بت|ميغابت|ميجا|ميغا)(?![A-Za-z\u0600-\u06FF])",
        RegexOptions.IgnoreCase | RegexOptions.CultureInvariant);

    /// The speed written in the server name, in Mbps, or null when the name has none.
    /// The first speed in the name wins. Arabic-Indic digits are read too ("٤١ ميجا").
    public static double? ParseSpeedMbps(string name)
    {
        if (string.IsNullOrEmpty(name)) return null;
        var m = SpeedInName.Match(NormalizeDigits(name));
        if (!m.Success) return null;
        var text = m.Groups[1].Value.Replace(',', '.').Replace('\u066B', '.');
        return double.TryParse(text, NumberStyles.Float, CultureInfo.InvariantCulture, out var speed)
            ? speed
            : (double?)null;
    }

    static string NormalizeDigits(string name)
    {
        char[] chars = null;
        for (int i = 0; i < name.Length; i++)
        {
            char c = name[i];
            char ascii =
                c >= '\u0660' && c <= '\u0669' ? (char)('0' + c - '\u0660') :   // Arabic-Indic
                c >= '\u06F0' && c <= '\u06F9' ? (char)('0' + c - '\u06F0') :   // Eastern Arabic-Indic
                c;
            if (ascii == c) continue;
            chars ??= name.ToCharArray();
            chars[i] = ascii;
        }
        return chars == null ? name : new string(chars);
    }

    /// The index to switch to. Preferred is true only for the ping + speed rule;
    /// otherwise Index is simply the next server, as failover always did.
    /// pings holds the latest known measurement per server (null = unmeasured,
    /// still measuring, or failed); failed holds the servers that already failed
    /// since the last successful connection. Neither is invented here.
    public static (int Index, bool Preferred, int PingMs, double SpeedMbps) Choose(
        IList<Server> list, int current,
        IReadOnlyDictionary<Server, int?> pings, ISet<Server> failed)
    {
        int best = -1, bestPing = int.MaxValue;
        double bestSpeed = 0;
        for (int i = 0; i < list.Count; i++)
        {
            if (i == current) continue;
            var s = list[i];
            if (failed != null && failed.Contains(s)) continue;
            if (pings == null || !pings.TryGetValue(s, out var ping) || !ping.HasValue) continue;
            var speed = ParseSpeedMbps(s.Name);
            if (!speed.HasValue || speed.Value <= MinSpeedMbps) continue;
            // lowest ping wins; a tie goes to the faster name, then to list order
            if (ping.Value < bestPing || (ping.Value == bestPing && speed.Value > bestSpeed))
            {
                best = i;
                bestPing = ping.Value;
                bestSpeed = speed.Value;
            }
        }
        if (best >= 0) return (best, true, bestPing, bestSpeed);
        return (list.Count == 0 ? current : (current + 1) % list.Count, false, -1, 0);
    }
}
