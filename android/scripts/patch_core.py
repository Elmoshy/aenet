# adapts the engine module to the current libv2ray API and to the config the current core reads.
# The bundled core (Xray 1.8.x, android/xray.version = bundled) already matches the engine module:
# it reads the nested outbound settings and has no pin field, so nothing here applies to it.
import shutil
import sys
VERSION = (sys.argv[1] if len(sys.argv) > 1 else "").strip()
if VERSION == "bundled":
    print("patch_core: bundled core, the engine module is used as it is")
    raise SystemExit(0)
B = "v2ray/src/main/java/dev/dev7/lib/v2ray/"
shutil.copy("scripts/V2rayCoreExecutor.java", B + "core/V2rayCoreExecutor.java")


def fail(why):
    raise SystemExit("patch_core: " + why)


P = B + "utils/Utilities.java"
s = open(P, encoding="utf-8").read()

# ---- share links are parsed by the app now; anything that is not JSON only asks for the template
a = s.index("    public static String normalizeV2rayFullConfig(")
b = s.index("    public static boolean refillV2rayConfig(")
s = s[:a] + """    public static String normalizeV2rayFullConfig(String config){
        if (config.trim().startsWith("{")) return config;
        return V2rayConstants.DEFAULT_FULL_JSON_CONFIG.replace(DEFAULT_OUT_BOUND_PLACE_IN_FULL_JSON_CONFIG,
                "{\\"tag\\":\\"proxy\\",\\"protocol\\":\\"freedom\\"}");
    }

""" + s[b:]

# ---- the server address the service copies out of the config
# Xray 26 removed the nested outbound settings ("settings.vnext", "settings.servers"): the address and
# the port now sit flat inside "settings". refillV2rayConfig still looked for the nested form, so its
# second lookup threw out of the catch block, the method returned false, and V2rayController.startV2ray
# returned without starting anything at all - the tunnel never came up and the screen waited for ever.
# Read the flat form first, keep the old shapes as a fallback, and never fail the whole config over it.
OLD_START = ('            try {\n'
             '                currentConfig.currentServerAddress = config_json.getJSONArray("outbounds")'
             '.getJSONObject(0).getJSONObject("settings").getJSONArray("vnext").getJSONObject(0).getString("address");\n')
OLD_END = 'getJSONArray("servers").getJSONObject(0).getInt("port");\n            }\n'
if s.count(OLD_START) != 1:
    fail("the server address block moved in refillV2rayConfig")
a = s.index(OLD_START)
b = s.index(OLD_END, a) + len(OLD_END)
NEW = """            // the current core takes the server flat in "settings" ("vnext" and "servers" are
            // removed features). A config without a readable address is not fatal: the tunnel still
            // starts, only the copy the service keeps stays at its default.
            try {
                JSONObject settings_json = config_json.getJSONArray("outbounds").getJSONObject(0).getJSONObject("settings");
                try {
                    currentConfig.currentServerAddress = settings_json.getString("address");
                    currentConfig.currentServerPort = settings_json.getInt("port");
                } catch (Exception flat) {
                    try {
                        currentConfig.currentServerAddress = settings_json.getJSONArray("vnext").getJSONObject(0).getString("address");
                        currentConfig.currentServerPort = settings_json.getJSONArray("vnext").getJSONObject(0).getInt("port");
                    } catch (Exception nested) {
                        currentConfig.currentServerAddress = settings_json.getJSONArray("servers").getJSONObject(0).getString("address");
                        currentConfig.currentServerPort = settings_json.getJSONArray("servers").getJSONObject(0).getInt("port");
                    }
                }
            } catch (Exception e) {
                Log.w(Utilities.class.getSimpleName(), "startCore warn => can`t read the server address.");
            }
"""
s = s[:a] + NEW + s[b:]

if 'settings_json.getString("address")' not in s:
    fail("the flat server address was not written")

open(P, "w", encoding="utf-8").write(s)
print("core patched")
