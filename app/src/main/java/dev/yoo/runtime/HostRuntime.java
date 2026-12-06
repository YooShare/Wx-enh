package dev.yoo.runtime;

import dev.yoo.BuildConfig;
import dev.yoo.YooHostScope;

import android.app.Application;
import android.content.Context;
import android.os.Process;
import dev.yoo.compat.xposed.HostPackage;
import dev.yoo.compat.xposed.XC_MethodHook;
import dev.yoo.compat.xposed.XposedBridge;
import dev.yoo.crash.CrashReportRuntime;
import dev.yoo.dexkit.DexBridgeHolder;
import dev.yoo.dexkit.DexFinder;
import dev.yoo.event.EventBus;
import dev.yoo.hooks.api.media.WeChatImageApi;
import dev.yoo.hooks.core.DexInstallScheduler;
import dev.yoo.hooks.core.FeatureContext;
import dev.yoo.hooks.core.FeatureManager;
import dev.yoo.hooks.core.FeatureRegistry;
import dev.yoo.hooks.core.HookRegistry;
import dev.yoo.loader.utils.NativeLibraryLoader;
import dev.yoo.preferences.ConfigStore;
import dev.yoo.ui.UIRegistry;
import dev.yoo.utils.HLog;
import dev.yoo.utils.KavaReflector;
import org.luckypray.dexkit.DexKitBridge;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Normal initialization coordinator, called only by ModernEntry after target validation.
 * Native/DexKit/config/feature initialization retain their original ordering.
 * FeatureRegistry owns main-process features. Declared AppBrand processes only load enabled
 * local plugins; they do not create shared DexKit, task senders or other feature hooks.
 */
public final class HostRuntime {
    private static final String TAG = "[Yoo:Runtime]";
    private static final Object DEXKIT_CREATE_LOCK = new Object();
    private static final Map<String, DexKitBridge> DEXKIT_BRIDGES = new ConcurrentHashMap<>();
    private final EventBus eventBus = EventBus.get();
    private final UIRegistry uiRegistry = UIRegistry.get();
    private final AtomicBoolean entryInstalled = new AtomicBoolean();
    private final AtomicBoolean initializationStarted = new AtomicBoolean();
    private FeatureManager featureManager;
    private FeatureContext featureContext;

    public void onPackageReady(HostPackage host) {
        if (!YooModule.TARGET_PACKAGE.equals(host.packageName)
                || !YooHostScope.isSupportedProcess(host.processName)
                || !YooModule.isSupportedHostVersion(host.versionName, host.versionCode)
                || !Process.is64Bit() || !entryInstalled.compareAndSet(false, true)) return;

        final boolean appBrandProcess = YooHostScope.isAppBrandProcess(host.processName);
        // Mars is only required by main-process media APIs, not by the AppBrand plugin bootstrap.
        if (!appBrandProcess) {
            try {
                WeChatImageApi.installMarsCdnManagerHook(host.classLoader,
                        message -> HLog.e("[Yoo:WechatApi] " + message));
            } catch (Throwable failure) {
                HLog.e(TAG + " 媒体能力早期安装失败，不阻止设置及其它功能", failure);
            }
        }
        String applicationName = host.appInfo.className;
        Class<?> applicationType = Application.class;
        if (applicationName != null && !applicationName.isEmpty()) {
            if (applicationName.startsWith(".")) applicationName = host.packageName + applicationName;
            else if (!applicationName.contains(".")) applicationName = host.packageName + "." + applicationName;
            applicationType = KavaReflector.loadClass(applicationName, host.classLoader);
            if (applicationType == null || !Application.class.isAssignableFrom(applicationType)) {
                throw new IllegalStateException("Invalid host Application: " + applicationName);
            }
        }
        Method onCreate = KavaReflector.findMethodRecursive(applicationType, "onCreate");
        if (onCreate == null) throw new NoSuchMethodError(applicationType.getName() + ".onCreate()");
        // Hook the actual override (or its inherited implementation), not an intermediate super call.
        HookRegistry.get().add(XposedBridge.hookMethod(onCreate, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        Application app = (Application) param.thisObject;
                        if (!appBrandProcess && YooModule.TARGET_PACKAGE.equals(app.getPackageName())) {
                            try {
                                CrashReportRuntime.prepare(app);
                            } catch (Throwable failure) {
                                HLog.e(TAG + " 异常记录器准备失败", failure);
                            }
                        }
                    }
                    @Override protected void afterHookedMethod(MethodHookParam param) {
                        Application app = (Application) param.thisObject;
                        if (param.hasThrowable() || !YooModule.TARGET_PACKAGE.equals(app.getPackageName())
                                || !initializationStarted.compareAndSet(false, true)) return;
                        if (appBrandProcess) {
                            try {
                                dev.yoo.hooks.items.script.ScriptPluginRuntime.installAppBrandProcess(
                                        app, resolveHostClassLoader(app, host), host.processName);
                            } catch (Throwable failure) {
                                HLog.e("[Yoo:Entry] 本地小程序插件初始化失败", failure);
                            }
                            return;
                        }
                        try {
                            CrashReportRuntime.install(app, HostRuntime.this.getClass().getClassLoader());
                        } catch (Throwable failure) {
                            HLog.e(TAG + " 异常记录器安装失败，不阻止模块初始化", failure);
                        }
                        new Thread(() -> initModule(app, host), "Yoo-Init").start();
                    }
                }));
    }

    private void initModule(Context hostContext, HostPackage host) {
        try {
            NativeLibraryLoader nativeLibraryLoader = new NativeLibraryLoader();
            nativeLibraryLoader.loadDexKit(hostContext, getClass().getClassLoader());
            // Audio is optional; its failure must not remove the existing Settings entry.
            try {
                nativeLibraryLoader.loadSilkCodec(hostContext, getClass().getClassLoader());
            } catch (Throwable failure) {
                HLog.e(TAG + " 音频库不可用，不阻止设置及其它功能", failure);
            }
            Context moduleContext = createModuleContext(hostContext);
            ConfigStore configStore = new ConfigStore(hostContext);

            DexInstallScheduler.runDexKitTask(() -> {
                String apkPath = host.appInfo.sourceDir;
                ClassLoader hostClassLoader = resolveHostClassLoader(hostContext, host);
                DexKitBridge dexKit = createDexKitBridge(apkPath);
                DexFinder finder = new DexFinder(dexKit, hostClassLoader, hostContext);
                try {
                    WeChatImageApi.installMarsCdnManagerHook(finder.marsCdnManagerClass,
                            message -> HLog.e("[Yoo:WechatApi] " + message));
                } catch (Throwable failure) {
                    HLog.e(TAG + " 媒体能力安装失败，不阻止设置及其它功能", failure);
                }
                DexBridgeHolder dexBridgeHolder = new DexBridgeHolder(
                        dexKit, finder, hostClassLoader, apkPath);
                featureContext = new FeatureContext(hostContext,
                        moduleContext != null ? moduleContext : hostContext,
                        hostClassLoader, host, dexKit, finder, eventBus, configStore,
                        dexBridgeHolder, uiRegistry);
                featureManager = FeatureRegistry.createDefaultManager();
                featureManager.installAll(featureContext);
            });
        } catch (Throwable failure) {
            HLog.e(TAG + " 初始化失败", failure);
        }
    }

    private Context createModuleContext(Context hostContext) {
        try {
            return dev.yoo.hooks.items.script.agent.ModuleResourceContext.createModuleContext(hostContext);
        } catch (Throwable failure) {
            HLog.e(TAG + " 创建模块 Context 失败", failure);
            return null;
        }
    }

    private ClassLoader resolveHostClassLoader(Context hostContext, HostPackage host) {
        ClassLoader contextClassLoader = null;
        ClassLoader threadClassLoader = null;
        try { contextClassLoader = hostContext.getClassLoader(); }
        catch (Throwable ignored) {}
        try { threadClassLoader = Thread.currentThread().getContextClassLoader(); }
        catch (Throwable ignored) {}
        if (isTinkerClassLoader(contextClassLoader)) return contextClassLoader;
        if (isTinkerClassLoader(threadClassLoader)) return threadClassLoader;
        if (contextClassLoader != null) return contextClassLoader;
        if (threadClassLoader != null) return threadClassLoader;
        return host.classLoader;
    }

    private DexKitBridge createDexKitBridge(String apkPath) {
        synchronized (DEXKIT_CREATE_LOCK) {
            String key = apkPath != null ? apkPath : "";
            DexKitBridge cached = DEXKIT_BRIDGES.get(key);
            if (cached != null) return cached;
            DexKitBridge bridge = DexKitBridge.createManaged(apkPath, 30_000L);
            DEXKIT_BRIDGES.put(key, bridge);
            return bridge;
        }
    }

    private boolean isTinkerClassLoader(ClassLoader classLoader) {
        if (classLoader == null) return false;
        String text = String.valueOf(classLoader);
        return text.contains("/tinker/") || text.contains("DelegateLastClassLoader");
    }
}
