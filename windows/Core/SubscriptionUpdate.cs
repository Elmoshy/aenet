using System.Security.Cryptography;
using System.Text;
using System.Text.Json;

namespace BatV2;

/// When each subscription was last refreshed successfully, and how often the
/// app should refresh them on its own. Pure scheduling logic lives here so it
/// can be reasoned about (and simulated) without a window or a network.
///
/// Records are keyed by the SHA-256 of the subscription link, never by the
/// link itself: the link is a secret and this file must not become a second
/// copy of it. Nothing here ever displays a link.
public sealed class SubscriptionUpdateRecord
{
    public DateTime? LastSuccessUtc { get; set; }
    public DateTime? LastAttemptUtc { get; set; }
}

public sealed class SubscriptionUpdateSettings
{
    /// 0 = off. Anything outside the offered choices falls back to the default.
    public int IntervalHours { get; set; } = SubscriptionAutoUpdate.DefaultHours;
    public Dictionary<string, SubscriptionUpdateRecord> Records { get; set; } = new();
}

public static class SubscriptionAutoUpdate
{
    public const int DefaultHours = 6;
    public static readonly int[] Choices = { 0, 1, 3, 4, 5, 6, 12, 24 };

    /// A failed refresh keeps the old servers and stays quiet; it is retried
    /// after this pause instead of on every timer tick, so a dead provider
    /// is not hammered and the user is not nagged.
    public static readonly TimeSpan RetryAfterFailure = TimeSpan.FromMinutes(30);

    public static int Normalize(int hours) =>
        Array.IndexOf(Choices, hours) >= 0 ? hours : DefaultHours;

    public static string KeyFor(string url)
    {
        using var sha = SHA256.Create();
        var hash = sha.ComputeHash(Encoding.UTF8.GetBytes(url ?? ""));
        var sb = new StringBuilder(hash.Length * 2);
        foreach (var b in hash) sb.Append(b.ToString("x2"));
        return sb.ToString();
    }

    /// The moment the next automatic refresh becomes due, or null when
    /// automatic updates are off. A subscription that never refreshed
    /// successfully is due now (this is also the check on opening the app
    /// after the chosen period has passed).
    public static DateTime? NextDueUtc(SubscriptionUpdateRecord record, DateTime nowUtc, int intervalHours)
    {
        intervalHours = Normalize(intervalHours);
        if (intervalHours == 0) return null;
        var success = record?.LastSuccessUtc;
        // no success yet, or a stamp from the future (clock moved): the stamp
        // cannot be trusted to schedule from, so refresh instead of stalling
        if (success == null || success.Value > nowUtc) return nowUtc;
        return success.Value.AddHours(intervalHours);
    }

    /// Due for an attempt right now: the period has passed since the last
    /// success, and a recent failed attempt is still cooling down.
    public static bool IsDue(SubscriptionUpdateRecord record, DateTime nowUtc, int intervalHours)
    {
        var due = NextDueUtc(record, nowUtc, intervalHours);
        if (due == null || nowUtc < due.Value) return false;
        var attempt = record?.LastAttemptUtc;
        var success = record?.LastSuccessUtc;
        // only a failed attempt cools down: one after the last success (or
        // with no success at all), and not one stamped in the future
        bool failedAttempt = attempt != null && attempt.Value <= nowUtc &&
            (success == null || attempt.Value > success.Value);
        return !failedAttempt || nowUtc - attempt.Value >= RetryAfterFailure;
    }

    public static string DescribeInterval(int intervalHours) =>
        Normalize(intervalHours) switch
        {
            0 => "Off",
            1 => "Every hour",
            var h => $"Every {h} hours"
        };
}

/// Loads and saves SubscriptionUpdateSettings next to servers.json, with the
/// same write-temp-then-replace care. A missing or damaged file simply means
/// the defaults (every 6 hours, nothing refreshed yet).
public static class SubscriptionUpdateStore
{
    static readonly JsonSerializerOptions Opt = new()
    {
        PropertyNamingPolicy = JsonNamingPolicy.SnakeCaseLower,
        WriteIndented = true
    };

    static string File_ => System.IO.Path.Combine(Store.Dir, "subscription-update.json");

    public static SubscriptionUpdateSettings Load()
    {
        try
        {
            var settings = JsonSerializer.Deserialize<SubscriptionUpdateSettings>(
                File.ReadAllText(File_), Opt) ?? new SubscriptionUpdateSettings();
            settings.IntervalHours = SubscriptionAutoUpdate.Normalize(settings.IntervalHours);
            settings.Records ??= new Dictionary<string, SubscriptionUpdateRecord>();
            return settings;
        }
        catch { return new SubscriptionUpdateSettings(); }
    }

    public static void Save(SubscriptionUpdateSettings settings)
    {
        var temp = File_ + ".tmp";
        try
        {
            settings.IntervalHours = SubscriptionAutoUpdate.Normalize(settings.IntervalHours);
            File.WriteAllText(temp, JsonSerializer.Serialize(settings, Opt));
            if (File.Exists(File_)) File.Replace(temp, File_, null, true);
            else File.Move(temp, File_);
        }
        catch
        {
            try { if (File.Exists(temp)) File.Delete(temp); } catch { }
        }
    }
}
