"""Small fixes on top of the pinned V2ray-Android module. Fails the build if an anchor moved."""
B = "v2ray/src/main/java/dev/dev7/lib/v2ray/"
def sub(f, a, b):
    p = B + f
    s = open(p, encoding="utf-8").read()
    if s.count(a) != 1:
        raise SystemExit("patch_engine: anchor not found once in %s: %s" % (f, a))
    open(p, "w", encoding="utf-8").write(s.replace(a, b))

T = "core/Tun2SocksExecutor.java"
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
print("engine patched")
