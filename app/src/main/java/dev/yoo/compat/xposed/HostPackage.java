package dev.yoo.compat.xposed;

import android.content.pm.ApplicationInfo;
import java.util.Objects;

/** Immutable host identity supplied by ModernEntry after all target checks pass. */
public final class HostPackage {
    public final String packageName;
    public final String processName;
    public final ClassLoader classLoader;
    public final ApplicationInfo appInfo;
    public final boolean isFirstApplication;
    public final String versionName;
    public final long versionCode;

    public HostPackage(String packageName, String processName, ClassLoader classLoader,
                       ApplicationInfo appInfo, String versionName, long versionCode) {
        this.packageName = Objects.requireNonNull(packageName);
        this.processName = Objects.requireNonNull(processName);
        this.classLoader = Objects.requireNonNull(classLoader);
        this.appInfo = Objects.requireNonNull(appInfo);
        this.isFirstApplication = true;
        this.versionName = Objects.requireNonNull(versionName);
        this.versionCode = versionCode;
    }
}
