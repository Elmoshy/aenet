using System.Globalization;
using System.Net.NetworkInformation;

namespace BatV2;

static class Traffic
{
    static long lastRx;
    static long lastTx;
    static DateTime lastAt;
    static double rxRate;
    static double txRate;
    static bool primed;

    public static void Reset()
    {
        primed = false;
        rxRate = 0;
        txRate = 0;
        lastRx = 0;
        lastTx = 0;
    }

    public static void Sample(out string down, out string up)
    {
        long rx = 0, tx = 0;
        try
        {
            foreach (var ni in NetworkInterface.GetAllNetworkInterfaces())
            {
                if (ni.NetworkInterfaceType == NetworkInterfaceType.Loopback) continue;
                if (ni.OperationalStatus != OperationalStatus.Up) continue;
                var st = ni.GetIPStatistics();
                if (st == null) continue;
                rx += st.BytesReceived;
                tx += st.BytesSent;
            }
        }
        catch
        {
        }

        var now = DateTime.UtcNow;
        if (!primed || now <= lastAt)
        {
            lastRx = rx;
            lastTx = tx;
            lastAt = now;
            primed = true;
            rxRate = 0;
            txRate = 0;
            down = Format(0);
            up = Format(0);
            return;
        }

        double secs = (now - lastAt).TotalSeconds;
        double r = secs > 0 ? (rx - lastRx) / secs : 0;
        double t = secs > 0 ? (tx - lastTx) / secs : 0;
        if (r < 0) r = 0;
        if (t < 0) t = 0;
        rxRate = rxRate * 0.6 + r * 0.4;
        txRate = txRate * 0.6 + t * 0.4;
        lastRx = rx;
        lastTx = tx;
        lastAt = now;
        down = Format(rxRate);
        up = Format(txRate);
    }

    static string Format(double bps)
    {
        if (bps < 1) return "0 B/s";
        if (bps < 1024) return ((int)bps).ToString(CultureInfo.InvariantCulture) + " B/s";
        if (bps < 1024 * 1024) return (bps / 1024).ToString("0.0", CultureInfo.InvariantCulture) + " KB/s";
        return (bps / (1024 * 1024)).ToString("0.0", CultureInfo.InvariantCulture) + " MB/s";
    }
}
