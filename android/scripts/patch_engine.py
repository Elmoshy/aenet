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
N = "services/NotificationService.java"
# report tun2socks dying on its own (it used to stay "connected" with no traffic)
sub(T, "    private Process tun2SocksProcess;\n", "    private Process tun2SocksProcess;\n    private volatile boolean stopping;\n")
sub(T, "    public void stopTun2Socks() {\n", "    public void stopTun2Socks() {\n        stopping = true;\n")
sub(T, "        ArrayList<String> tun2SocksCommands", "        stopping = false;\n        ArrayList<String> tun2SocksCommands")
sub(T,
    "                    tun2SocksProcess.waitFor();\n",
    """                    Process own = tun2SocksProcess;
                    own.waitFor();
                    if (!stopping && own == tun2SocksProcess) {
                        tun2SocksListener.OnTun2SocksHasMassage(V2rayConstants.CORE_STATES.STOPPED, "T2S -> exited unexpectedly");
                    }
""")
sub(S,
    '        Log.i("TUN2SOCKS", newMessage);\n',
    '''        Log.i("TUN2SOCKS", newMessage);
        if (newMessage.endsWith("exited unexpectedly")) {
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                if (v2rayCoreExecutor != null) v2rayCoreExecutor.stopCore(true);
            });
        }
''')
# a quick stop/start must be able to set the tunnel up again, and revoke must stop the core too
sub(S, "            staticsBroadCastService.sendDisconnectedBroadCast(this);\n", "            isServiceSetupStarted = false;\n            staticsBroadCastService.sendDisconnectedBroadCast(this);\n")
sub(S, "    public void onRevoke() {\n        stopService();\n", "    public void onRevoke() {\n        if (v2rayCoreExecutor != null) v2rayCoreExecutor.stopCore(false);\n        stopService();\n")

# Both foreground services share one notification ID. The KeepService notification can
# survive a VPN stop while the connected state uses the engine's traffic notification.
sub(S, "            notificationService.dismissNotification();\n            stopForeground(true);\n", "            notificationService.dismissNotification();\n            stopForeground(false);\n")
sub(N, "            mNotificationManager.cancel(NOTIFICATION_ID);\n", "            // KeepService owns the shared notification ID after the VPN service stops.\n")

# The traffic notification carries every action; Disconnect is routed through the app so
# Guard sees the user's intent before the VPN service reports that it stopped.
sub(N,
    "        Intent disconnectIntent = new Intent(targetService, targetService.getClass());\n        disconnectIntent.setPackage(targetService.getPackageName());\n        disconnectIntent.putExtra(V2rayConstants.V2RAY_SERVICE_COMMAND_EXTRA, V2rayConstants.SERVICE_COMMANDS.STOP_SERVICE);\n        PendingIntent disconnectPendingIntent = PendingIntent.getService(targetService, 0, disconnectIntent, judgeForNotificationFlag());\n",
    """        String receiver = targetService.getPackageName() + ".ConnectionNotificationReceiver";
        Intent disconnectIntent = new Intent();
        disconnectIntent.setComponent(new android.content.ComponentName(targetService.getPackageName(), receiver));
        disconnectIntent.setAction("com.bat.v2.action.NOTIFICATION_DISCONNECT");
        PendingIntent disconnectPendingIntent = PendingIntent.getBroadcast(targetService, 0, disconnectIntent, judgeForNotificationFlag());
        Intent restartIntent = new Intent(disconnectIntent).setAction("com.bat.v2.action.NOTIFICATION_RESTART");
        PendingIntent restartPendingIntent = PendingIntent.getBroadcast(targetService, 78, restartIntent, judgeForNotificationFlag());
        Intent stopIntent = new Intent(disconnectIntent).setAction("com.bat.v2.action.NOTIFICATION_STOP");
        PendingIntent stopPendingIntent = PendingIntent.getBroadcast(targetService, 79, stopIntent, judgeForNotificationFlag());
""")
sub(N,
    '                .addAction(android.R.drawable.btn_minus, "Disconnect", disconnectPendingIntent);\n',
    '                .addAction(android.R.drawable.ic_media_play, appString(targetService, "notification_action_restart", "Restart"), restartPendingIntent)\n                .addAction(android.R.drawable.ic_menu_close_clear_cancel, appString(targetService, "notification_action_stop", "Stop"), stopPendingIntent)\n                .addAction(android.R.drawable.btn_minus, appString(targetService, "disconnect", "Disconnect"), disconnectPendingIntent);\n')
sub(N,
    "    private NotificationManager getNotificationManager(final Service targetService) {\n",
    """    private String appString(Service targetService, String name, String fallback) {
        int id = targetService.getResources().getIdentifier(name, "string", targetService.getPackageName());
        return id == 0 ? fallback : targetService.getString(id);
    }

    private NotificationManager getNotificationManager(final Service targetService) {
""")
print("engine patched")
