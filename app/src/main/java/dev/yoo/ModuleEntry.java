package dev.yoo;

import dev.yoo.compat.xposed.HostPackage;

/** Stable startup facade retained for integrations using the previous class name. */
public final class ModuleEntry {
    private final dev.wxenh.runtime.HostRuntime delegate = new dev.wxenh.runtime.HostRuntime();
    public void onPackageReady(HostPackage host) { delegate.onPackageReady(host); }
}
