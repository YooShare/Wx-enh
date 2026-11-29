package h.Hchat;

/** Process names are fixed by the verified 8.0.78 manifest, not a broad prefix match. */
public final class WxEnhHostScope {
    private WxEnhHostScope() {}

    public static boolean isAppBrandProcess(String processName) {
        if (processName == null) return false;
        for (int index = 0; index <= 4; index++) {
            if (("com.tencent.mm:appbrand" + index).equals(processName)) return true;
        }
        return false;
    }

    public static boolean isSupportedProcess(String processName) {
        return "com.tencent.mm".equals(processName) || isAppBrandProcess(processName);
    }
}
