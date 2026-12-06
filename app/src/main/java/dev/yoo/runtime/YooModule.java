package dev.yoo.runtime;

import dev.yoo.YooHostScope;

import android.app.Application;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.os.Process;
import dev.yoo.compat.xposed.HostPackage;
import dev.yoo.compat.xposed.XC_MethodHook;
import dev.yoo.compat.xposed.XposedBridge;
import dev.yoo.utils.HLog;
import dev.yoo.utils.KavaReflector;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;

/** API 102 entry; the compatibility facade never loads the legacy Xposed API. */
public class YooModule extends XposedModule {
    public static final String TARGET_PACKAGE = "com.tencent.mm";
    /** Loading eligibility is not a claim that every capability supports this version. */
    public static boolean isSupportedHostVersion(String versionName, long versionCode) {
        return dev.yoo.compat.WeChatHostCompatibility.canAttempt(versionName, versionCode);
    }
    private final AtomicBoolean packageReady = new AtomicBoolean();
    private final AtomicBoolean versionChecked = new AtomicBoolean();
    private String processName;
    private boolean targetProcess;
    private volatile XC_MethodHook.Unhook versionGate;
    private HostRuntime delegate;

    @Override public void onModuleLoaded(ModuleLoadedParam param) {
        processName = param.getProcessName();
        targetProcess = !param.isSystemServer() && YooHostScope.isSupportedProcess(processName)
                && Process.is64Bit();
        if (targetProcess) {
            XposedBridge.initialize(this);
            dev.yoo.loader.utils.NativeLibraryLoader.registerModuleApkPath(
                    getModuleApplicationInfo().sourceDir);
        }
    }

    @Override public void onPackageReady(PackageReadyParam param) {
        if (!targetProcess || !param.isFirstPackage()
                || !TARGET_PACKAGE.equals(param.getPackageName())
                || !TARGET_PACKAGE.equals(param.getApplicationInfo().packageName)
                || !TARGET_PACKAGE.equals(param.getApplicationInfo().processName)
                || !packageReady.compareAndSet(false, true)) return;
        try {
            Method attach = KavaReflector.findDeclaredMethod(Application.class, "attach", Context.class);
            if (attach == null) throw new NoSuchMethodError("android.app.Application.attach(Context)");
            // PackageReady precedes Application creation. Its base Context is first available here,
            // before Tinker attachBaseContext/onBaseContextAttached and before any feature hooks.
            versionGate = XposedBridge.hookMethod(attach, new XC_MethodHook(PRIORITY_HIGHEST) {
                @Override protected void beforeHookedMethod(MethodHookParam hookParam) {
                    Context base = (Context) hookParam.args[0];
                    if (!TARGET_PACKAGE.equals(base.getPackageName())
                            || !versionChecked.compareAndSet(false, true)) return;
                    try {
                        PackageInfo info = base.getPackageManager().getPackageInfo(TARGET_PACKAGE, 0);
                        long code = Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
                        if (!TARGET_PACKAGE.equals(info.packageName)
                                || !isSupportedHostVersion(info.versionName, code)) {
                            HLog.e("[Yoo:Bootstrap] 宿主包或版本信息无效: " + info.versionName + " (" + code + ")");
                            return;
                        }
                        HostPackage host = new HostPackage(TARGET_PACKAGE, processName,
                                param.getClassLoader(), param.getApplicationInfo(), info.versionName, code);
                        delegate = new HostRuntime();
                        delegate.onPackageReady(host);
                    } catch (Throwable failure) {
                        HLog.e("[Yoo:Bootstrap] 宿主版本校验或入口初始化失败", failure);
                    } finally {
                        XC_MethodHook.Unhook gate = versionGate;
                        versionGate = null;
                        if (gate != null) gate.unhook();
                    }
                }
            });
        } catch (Throwable failure) {
            HLog.e("[Yoo:Bootstrap] API102 版本门安装失败", failure);
        }
    }
}
