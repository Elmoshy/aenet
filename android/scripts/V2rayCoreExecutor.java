package dev.dev7.lib.v2ray.core;

import static dev.dev7.lib.v2ray.utils.V2rayConstants.V2RAY_SERVICE_CURRENT_CONFIG_DELAY_BROADCAST_EXTRA;
import static dev.dev7.lib.v2ray.utils.V2rayConstants.V2RAY_SERVICE_CURRENT_CONFIG_DELAY_BROADCAST_INTENT;
import static dev.dev7.lib.v2ray.utils.Utilities.getDeviceIdForXUDPBaseKey;
import static dev.dev7.lib.v2ray.utils.Utilities.getUserAssetsPath;

import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.util.Log;

import org.json.JSONObject;

import dev.dev7.lib.v2ray.interfaces.V2rayServicesListener;
import dev.dev7.lib.v2ray.model.V2rayConfigModel;
import dev.dev7.lib.v2ray.utils.Utilities;
import dev.dev7.lib.v2ray.utils.V2rayConstants;
import go.Seq;
import libv2ray.Libv2ray;
import libv2ray.CoreCallbackHandler;
import libv2ray.CoreController;

public class V2rayCoreExecutor {

    private V2rayConstants.CORE_STATES coreState;
    public V2rayServicesListener v2rayServicesListener;


    private final CoreController controller = Libv2ray.newCoreController(new CoreCallbackHandler() {
        @Override public long startup() { return 0; }
        @Override public long shutdown() { return 0; }
        @Override public long onEmitStatus(long l, String s) { return 0; }
    });
    // the core reports totals, the notification wants the amount since the last read
    private long pendingUp, pendingDown;

    public V2rayCoreExecutor(final Service targetService) {
        this.v2rayServicesListener = (V2rayServicesListener) targetService;
        Seq.setContext(targetService);
        Libv2ray.initCoreEnv(getUserAssetsPath(targetService.getApplicationContext()), getDeviceIdForXUDPBaseKey());
        coreState = V2rayConstants.CORE_STATES.IDLE;
        Log.d(V2rayCoreExecutor.class.getSimpleName(), "V2rayCoreExecutor -> New initialize from : " + targetService.getClass().getSimpleName());
    }

    public void startCore(final V2rayConfigModel v2rayConfig) {
        try {
            stopCore(false);
            // the app excludes itself from the VPN, so the core's sockets need no protect()
            controller.startLoop(v2rayConfig.fullJsonConfig, 0);
            coreState = V2rayConstants.CORE_STATES.RUNNING;
            v2rayServicesListener.startService();
        } catch (Exception e) {
            Log.e(V2rayCoreExecutor.class.getSimpleName(), "startCore =>", e);
            coreState = V2rayConstants.CORE_STATES.STOPPED;
            v2rayServicesListener.stopService();
        }
    }

    public void stopCore(final boolean shouldStopService) {
        try {
            if (controller.getIsRunning()) {
                controller.stopLoop();
                if (shouldStopService) {
                    v2rayServicesListener.stopService();
                }
                coreState = V2rayConstants.CORE_STATES.STOPPED;
            }
        } catch (Exception e) {
            Log.d(V2rayCoreExecutor.class.getSimpleName(), "stopCore =>", e);
        }
    }

    private void readStats() {
        for (String item : controller.queryAllOutboundTrafficStats().split(";")) {
            String[] f = item.split(",");
            if (f.length != 3 || !(f[0].equals("proxy") || f[0].equals("block"))) continue;
            try {
                if (f[1].equals("uplink")) pendingUp += Long.parseLong(f[2]);
                else pendingDown += Long.parseLong(f[2]);
            } catch (NumberFormatException ignore) {}
        }
    }

    public synchronized long getDownloadSpeed() {
        readStats();
        long v = pendingDown; pendingDown = 0; return v;
    }

    public synchronized long getUploadSpeed() {
        readStats();
        long v = pendingUp; pendingUp = 0; return v;
    }

    public V2rayConstants.CORE_STATES getCoreState() {
        if (coreState == V2rayConstants.CORE_STATES.RUNNING) {
            if (!controller.getIsRunning()) {
                coreState = V2rayConstants.CORE_STATES.STOPPED;
            }
            return coreState;
        }
        return coreState;
    }

    public void broadCastCurrentServerDelay() {
        try {
            if (v2rayServicesListener != null) {
                int serverDelay = (int) controller.measureDelay("https://www.gstatic.com/generate_204");
                Intent serverDelayBroadcast = new Intent(V2RAY_SERVICE_CURRENT_CONFIG_DELAY_BROADCAST_INTENT);
                serverDelayBroadcast.setPackage(v2rayServicesListener.getService().getPackageName());
                serverDelayBroadcast.putExtra(V2RAY_SERVICE_CURRENT_CONFIG_DELAY_BROADCAST_EXTRA, serverDelay);
                v2rayServicesListener.getService().sendBroadcast(serverDelayBroadcast);
            }
        } catch (Exception e) {
            Log.d(V2rayCoreExecutor.class.getSimpleName(), "broadCastCurrentServerDelay => ", e);
            Intent serverDelayBroadcast = new Intent(V2RAY_SERVICE_CURRENT_CONFIG_DELAY_BROADCAST_INTENT);
            serverDelayBroadcast.setPackage(v2rayServicesListener.getService().getPackageName());
            serverDelayBroadcast.putExtra(V2RAY_SERVICE_CURRENT_CONFIG_DELAY_BROADCAST_EXTRA, -1);
            v2rayServicesListener.getService().sendBroadcast(serverDelayBroadcast);
        }
    }

    public static long getConfigDelay(final String config) {
        try {
            JSONObject config_json = new JSONObject(config);
            config_json.remove("routing");
            config_json.remove("dns");
            JSONObject routing = new JSONObject();
            routing.put("domainStrategy", "IPIfNonMatch");
            config_json.put("routing", routing);
            config_json.put("dns", new JSONObject("{\n" +
                    "    \"hosts\": {\n" +
                    "        \"domain:googleapis.cn\": \"googleapis.com\"\n" +
                    "    },\n" +
                    "    \"servers\": [\n" +
                    "        \"1.1.1.1\"\n" +
                    "    ]\n" +
                    "}"));
            return Libv2ray.measureOutboundDelay(config_json.toString(), "");
        } catch (Exception json_error) {
            Log.d(V2rayCoreExecutor.class.getSimpleName(), "getCurrentServerDelay -> ", json_error);
            return -1;
        }
    }

}
