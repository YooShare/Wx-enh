package dev.yoo.tests;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import dev.yoo.compat.xposed.HostPackage;
import dev.yoo.compat.xposed.XposedBridge;
import dev.yoo.hooks.core.FeatureManager;
import dev.yoo.loader.utils.NativeLibraryLoader;
import dev.yoo.runtime.HostRuntime;
import dev.yoo.runtime.YooModule;
import dev.yoo.utils.HLog;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.concurrent.CancellationException;

public final class RuntimeStartupTest {
    private static int checks;
    private static final ClassLoader LOADER = RuntimeStartupTest.class.getClassLoader();
    private static void check(boolean value, String reason) {
        checks++;
        if (!value) throw new AssertionError(reason);
    }
    private static HostPackage host(String version, long code, String process) {
        return new HostPackage("com.tencent.mm", process, LOADER, new ApplicationInfo(), version, code);
    }
    private static void init(HostRuntime runtime) throws Throwable {
        Method init = HostRuntime.class.getDeclaredMethod("initModule", Context.class, HostPackage.class);
        init.setAccessible(true);
        try { init.invoke(runtime, new Context(), host("8.1.0", 4000, "com.tencent.mm")); }
        catch (InvocationTargetException error) { throw error.getCause(); }
    }
    private static void apiEntry(String process, boolean expectEntry) throws Throwable {
        XposedBridge.hooks.clear();
        YooModule entry = new YooModule();
        entry.onModuleLoaded(new XposedModule.ModuleLoadedParam() {
            public String getProcessName() { return process; }
            public boolean isSystemServer() { return false; }
        });
        entry.onPackageReady(new XposedModule.PackageReadyParam() {
            public boolean isFirstPackage() { return true; }
            public String getPackageName() { return "com.tencent.mm"; }
            public ApplicationInfo getApplicationInfo() { return new ApplicationInfo(); }
            public ClassLoader getClassLoader() { return LOADER; }
        });
        if (!expectEntry) {
            check(XposedBridge.hooks.isEmpty(), "unscoped API102 process rejected: " + process);
            return;
        }
        check(XposedBridge.hooks.size() == 1 && XposedBridge.hooks.get(0).method().getName().equals("attach"), "existing Application.attach lifecycle retained: " + process);
        XposedBridge.hooks.get(0).callback().before(null, new Context());
        check(XposedBridge.hooks.size() == 1 && XposedBridge.hooks.get(0).method().getName().equals("onCreate"), "unknown version reaches actual HostRuntime onCreate hook: " + process);
    }
    public static void main(String[] args) throws Throwable {
        apiEntry("com.tencent.mm", true);
        apiEntry("com.tencent.mm:appbrand4", true);
        apiEntry("com.tencent.mm:appbrand5", false);
        apiEntry("com.tencent.mm:push", false);
        check(HLog.errors.stream().anyMatch(text -> text.contains("未知宿主版本") && text.contains("尚未验证")), "unknown-version diagnostic does not claim validation");

        XposedBridge.hooks.clear();
        new HostRuntime().onPackageReady(host("8.0.78", 3220, "com.tencent.mm"));
        check(XposedBridge.hooks.size() == 1, "profile mismatch is metadata eligible, independent contract validation remains per feature");
        XposedBridge.hooks.clear();
        android.os.Process.bits64 = false;
        new HostRuntime().onPackageReady(host("8.1.0", 4000, "com.tencent.mm"));
        check(XposedBridge.hooks.isEmpty(), "HostRuntime still rejects 32-bit");
        android.os.Process.bits64 = true;
        new HostRuntime().onPackageReady(host("", 4000, "com.tencent.mm"));
        check(XposedBridge.hooks.isEmpty(), "HostRuntime rejects missing version metadata");

        FeatureManager.installs = 0;
        NativeLibraryLoader.silkError = new IllegalStateException("synthetic optional codec extraction failure");
        init(new HostRuntime());
        check(FeatureManager.installs == 1, "optional Silk failure cannot suppress feature installation");
        check(HLog.errors.stream().anyMatch(text -> text.contains("Silk 编解码初始化失败")), "optional native failure is recorded");
        NativeLibraryLoader.silkError = null;
        NativeLibraryLoader.failDex = true;
        init(new HostRuntime());
        check(FeatureManager.installs == 1, "required DexKit load failure still stops shared bridge bootstrap");
        NativeLibraryLoader.failDex = false;
        NativeLibraryLoader.silkError = new CancellationException("unloaded generation");
        boolean cancelled = false;
        try { init(new HostRuntime()); } catch (CancellationException expected) { cancelled = true; }
        check(cancelled && FeatureManager.installs == 1, "cancellation remains observable and does not continue feature install");
        System.out.println("RuntimeStartupTest: PASS " + checks + " assertions (real API102 entry/runtime, synthetic Android/native hook boundaries)");
    }
}
