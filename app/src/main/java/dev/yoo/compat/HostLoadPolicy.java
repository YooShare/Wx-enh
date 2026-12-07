package dev.yoo.compat;

import dev.yoo.YooHostScope;

/** Bootstrap identity/metadata eligibility; feature contracts remain independently resolved. */
public final class HostLoadPolicy {
    public static final String TARGET_PACKAGE = "com.tencent.mm";

    private HostLoadPolicy() {}

    public static boolean hasVersionMetadata(String versionName, long versionCode) {
        return versionName != null && !versionName.trim().isEmpty() && versionCode > 0L;
    }

    public static boolean isEligible(String packageName, String processName, boolean is64Bit,
                                     String versionName, long versionCode) {
        return TARGET_PACKAGE.equals(packageName)
                && YooHostScope.isSupportedProcess(processName)
                && is64Bit && hasVersionMetadata(versionName, versionCode);
    }

    /** Exact profiles describe known contracts; a missing profile does not reject the host. */
    public static WeChatHostProfile knownProfile(String versionName, long versionCode) {
        return WeChatHostProfile.forVersion(versionName, versionCode);
    }
}
