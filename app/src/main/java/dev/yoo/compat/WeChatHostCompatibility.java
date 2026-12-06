package dev.yoo.compat;

/**
 * Loading policy, deliberately separate from the exact APK-verified binding profiles.
 * Package, process, API and ABI boundaries remain the entry point's responsibility.
 * An admitted runtime still has to satisfy each capability's own locator contract.
 */
public final class WeChatHostCompatibility {
    private WeChatHostCompatibility() {}

    public static boolean canAttempt(String versionName, long versionCode) {
        return versionName != null && !versionName.trim().isEmpty() && versionCode > 0L;
    }

    public static boolean isVerifiedHostVersion(String versionName, long versionCode) {
        return WeChatHostProfile.supports(versionName, versionCode);
    }
}
