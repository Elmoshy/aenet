# adapts the engine module to the current libv2ray API
import shutil
B = "v2ray/src/main/java/dev/dev7/lib/v2ray/"
shutil.copy("scripts/V2rayCoreExecutor.java", B + "core/V2rayCoreExecutor.java")
P = B + "utils/Utilities.java"
s = open(P, encoding="utf-8").read()
a = s.index("    public static String normalizeV2rayFullConfig(")
b = s.index("    public static boolean refillV2rayConfig(")
# share links are parsed by the app now; anything that is not JSON only asks for the template
s = s[:a] + """    public static String normalizeV2rayFullConfig(String config){
        if (config.trim().startsWith("{")) return config;
        return V2rayConstants.DEFAULT_FULL_JSON_CONFIG.replace(DEFAULT_OUT_BOUND_PLACE_IN_FULL_JSON_CONFIG,
                "{\\"tag\\":\\"proxy\\",\\"protocol\\":\\"freedom\\"}");
    }

""" + s[b:]
open(P, "w", encoding="utf-8").write(s)
print("core patched")
