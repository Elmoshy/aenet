"""Small fixes on top of the pinned V2ray-Android module. Fails the build if an anchor moved."""
B = "v2ray/src/main/java/dev/dev7/lib/v2ray/"
def sub(f, a, b):
    p = B + f
    s = open(p, encoding="utf-8").read()
    if s.count(a) != 1:
        raise SystemExit("patch_engine: anchor not found once in %s: %s" % (f, a))
    open(p, "w", encoding="utf-8").write(s.replace(a, b))

T = "core/Tun2SocksExecutor.java"
C = "utils/V2rayConstants.java"
S = "services/V2rayVPNService.java"
# report tun2socks dying on its own (it used to stay "connected" with no traffic)
sub(T, "    private Process tun2SocksProcess;\n", "    private Process tun2SocksProcess;\n    private volatile boolean stopping;\n")
sub(T, "    public void stopTun2Socks() {\n", "    public void stopTun2Socks() {\n        stopping = true;\n")
sub(T, "        ArrayList<String> tun2SocksCommands", "        stopping = false;\n        ArrayList<String> tun2SocksCommands")
sub(T, "                    tun2SocksProcess.waitFor();\n", "                    Process own = tun2SocksProcess;\n                    own.waitFor();\n                    if (!stopping && own == tun2SocksProcess) {\n                        tun2SocksListener.OnTun2SocksHasMassage(V2rayConstants.CORE_STATES.STOPPED, \"T2S -> exited unexpectedly\");\n                    }\n")
sub(S, '        Log.i("TUN2SOCKS", newMessage);\n', '        Log.i("TUN2SOCKS", newMessage);\n        if (newMessage.endsWith("exited unexpectedly")) {\n            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {\n                if (v2rayCoreExecutor != null) v2rayCoreExecutor.stopCore(true);\n            });\n        }\n')
# a quick stop/start must be able to set the tunnel up again, and revoke must stop the core too
sub(S, "            staticsBroadCastService.sendDisconnectedBroadCast(this);\n", "            isServiceSetupStarted = false;\n            staticsBroadCastService.sendDisconnectedBroadCast(this);\n")
sub(S, "    public void onRevoke() {\n        stopService();\n", "    public void onRevoke() {\n        if (v2rayCoreExecutor != null) v2rayCoreExecutor.stopCore(false);\n        stopService();\n")
# crash: stopForeground then a new startForegroundService on the same instance never called startForeground
X = "                    currentConfig = (V2rayConfigModel) intent.getSerializableExtra(V2rayConstants.V2RAY_SERVICE_CONFIG_EXTRA);\n"
sub(S, X, "                    notificationService = new NotificationService(this);\n" + X)
# crash: sticky restart with no intent
X = "    public int onStartCommand(Intent intent, int flags, int startId) {\n"
sub(S, X, X + "        if (intent == null) {\n            stopService();\n            return START_NOT_STICKY;\n        }\n")
# crash: unregistering a receiver that was never registered
sub(S, "        unregisterReceiver(serviceCommandBroadcastReceiver);\n", "        try { unregisterReceiver(serviceCommandBroadcastReceiver); } catch (Exception ignore) {}\n")
# crash: a quick stop nulls the field before the reader threads touch it
sub(T, "getFilesDir()).start();\n", "getFilesDir()).start();\n            final Process started = tun2SocksProcess;\n")
sub(T, "new Scanner(tun2SocksProcess.getInputStream())", "new Scanner(started.getInputStream())")
sub(T, "new Scanner(tun2SocksProcess.getErrorStream())", "new Scanner(started.getErrorStream())")
sub(T, "Process own = tun2SocksProcess;", "Process own = started;")
print("engine patched")

# ---- throughput
# The tun MTU was the Ethernet default. A mobile path is not Ethernet: 1280 is what the outer connection
# carries comfortably, and it keeps a UDP datagram (QUIC, DNS) from being split or dropped on the way.
# Both the interface and tun2socks have to agree on it, and the app overrides the default from its own
# MTU setting (V2rayConstants.tunMtu) before the tunnel starts.
sub(C, "public class V2rayConstants {\n",
    "public class V2rayConstants {\n    // set by the app from its own MTU setting, read by the tun builder and by tun2socks\n    public static volatile int tunMtu = 1280;\n")
sub(S, "builder.setMtu(1500);", "builder.setMtu(dev.dev7.lib.v2ray.utils.V2rayConstants.tunMtu);")
sub(T, '"--tunmtu", "1500",', '"--tunmtu", String.valueOf(dev.dev7.lib.v2ray.utils.V2rayConstants.tunMtu),')
# ---- IPv6
# The tun carried IPv4 only: an address and a default route for IPv4, nothing for IPv6, and tun2socks
# was started without an IPv6 address. Every IPv6 attempt (most CDNs prefer it) then left the phone
# outside the tunnel, or stalled, while IPv4 browsing looked fine. BadVPN tun2socks 1.999.130 has a
# full IPv6 path behind --netif-ip6addr; the tun and the relay just have to agree on the subnet.
sub(C, "    public static volatile int tunMtu = 1280;\n",
    "    public static volatile int tunMtu = 1280;\n    // carry IPv6 through the tunnel too; the app turns it off from its own switch\n    public static volatile boolean tunIpv6 = true;\n")
sub(S, '        builder.addRoute("0.0.0.0", 0);\n',
    '        builder.addRoute("0.0.0.0", 0);\n        if (dev.dev7.lib.v2ray.utils.V2rayConstants.tunIpv6) {\n            builder.addAddress("fdfe:dcba:9876::1", 126);\n            builder.addRoute("::", 0);\n        }\n')
sub(T, '                "--loglevel", "error"));\n',
    '                "--loglevel", "error"));\n        if (dev.dev7.lib.v2ray.utils.V2rayConstants.tunIpv6) {\n            tun2SocksCommands.add("--netif-ip6addr");\n            tun2SocksCommands.add("fdfe:dcba:9876::2");\n        }\n')
# the UDP relay is optional: with it off every UDP flow (QUIC, and the tunnel's own DNS) is dropped
sub(T, '"--enable-udprelay",', '')
sub(C, "    public static volatile boolean tunIpv6 = true;\n",
    "    public static volatile boolean tunIpv6 = true;\n    // carry UDP (QUIC, DNS) through the SOCKS5 relay; off drops every UDP flow\n    public static volatile boolean tunUdpRelay = true;\n")
sub(T, '        if (dev.dev7.lib.v2ray.utils.V2rayConstants.tunIpv6) {\n',
    '        if (dev.dev7.lib.v2ray.utils.V2rayConstants.tunUdpRelay) {\n            tun2SocksCommands.add("--enable-udprelay");\n            tun2SocksCommands.add("--udprelay-max-connections");\n            tun2SocksCommands.add("512");\n        }\n        if (dev.dev7.lib.v2ray.utils.V2rayConstants.tunIpv6) {\n')
