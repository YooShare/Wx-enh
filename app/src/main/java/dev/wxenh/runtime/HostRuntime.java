package dev.wxenh.runtime;

import dev.yoo.BuildConfig;
import dev.yoo.WxEnhHostScope;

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
import dev.yoo.preferences.TermsGate;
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
 * Native/DexKit/config/terms/feature initialization retain their original ordering.
 * FeatureRegistry owns main-process features. Declared AppBrand processes only load enabled
 * local plugins; they do not create shared DexKit, task senders or other feature hooks.
 */
public final class HostRuntime {
    private static final String TAG = "[Wx-enh:Runtime]";
    private static final Object DEXKIT_CREATE_LOCK = new Object();
    private static final Map<String, DexKitBridge> DEXKIT_BRIDGES = new ConcurrentHashMap<>();
    private final EventBus eventBus = EventBus.get();
    private final UIRegistry uiRegistry = UIRegistry.get();
    private final AtomicBoolean entryInstalled = new AtomicBoolean();
    private final AtomicBoolean initializationStarted = new AtomicBoolean();
    private FeatureManager featureManager;
    private FeatureContext featureContext;

    public void onPackageReady(HostPackage host) {
        if (!WxEnhModule.TARGET_PACKAGE.equals(host.packageName)
                || !WxEnhHostScope.isSupportedProcess(host.processName)
                || !WxEnhModule.TARGET_VERSION.equals(host.versionName)
                || host.versionCode != WxEnhModule.TARGET_VERSION_CODE
                || !Process.is64Bit() || !entryInstalled.compareAndSet(false, true)) return;

        final boolean appBrandProcess = WxEnhHostScope.isAppBrandProcess(host.processName);
        // Mars is only required by main-process media APIs, not by the AppBrand plugin bootstrap.
        if (!appBrandProcess) {
            WeChatImageApi.installMarsCdnManagerHook(host.classLoader,
                    message -> HLog.e("[Wx-enh:WechatApi] " + message));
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
                        if (!appBrandProcess && WxEnhModule.TARGET_PACKAGE.equals(app.getPackageName())
                                && TermsGate.INSTANCE.isAccepted(app)) {
                            CrashReportRuntime.prepare(app);
                        }
                    }
                    @Override protected void afterHookedMethod(MethodHookParam param) {
                        Application app = (Application) param.thisObject;
                        if (param.hasThrowable() || !WxEnhModule.TARGET_PACKAGE.equals(app.getPackageName())
                                || !initializationStarted.compareAndSet(false, true)) return;
                        if (appBrandProcess) {
                            if (TermsGate.INSTANCE.isAccepted(app)) {
                                try {
                                    dev.yoo.hooks.items.script.ScriptPluginRuntime.installAppBrandProcess(
                                            app, resolveHostClassLoader(app, host), host.processName);
                                } catch (Throwable failure) {
                                    HLog.e("[Wx-enh:Entry] 本地小程序插件初始化失败", failure);
                                }
                            }
                            return;
                        }
                        if (TermsGate.INSTANCE.isAccepted(app)) {
                            CrashReportRuntime.install(app, HostRuntime.this.getClass().getClassLoader());
                        }
                        new Thread(() -> initModule(app, host), "Yoo-Init").start();
                    }
                }));
    }

    private void initModule(Context hostContext, HostPackage host) {
        try {
            NativeLibraryLoader nativeLibraryLoader = new NativeLibraryLoader();
            nativeLibraryLoader.loadDexKit(hostContext, getClass().getClassLoader());
            nativeLibraryLoader.loadSilkCodec(hostContext, getClass().getClassLoader());
            Context moduleContext = createModuleContext(hostContext);
            ConfigStore configStore = new ConfigStore(hostContext);

            DexInstallScheduler.runDexKitTask(() -> {
                String apkPath = host.appInfo.sourceDir;
                ClassLoader hostClassLoader = resolveHostClassLoader(hostContext, host);
                DexKitBridge dexKit = createDexKitBridge(apkPath);
                DexFinder finder = new DexFinder(dexKit, hostClassLoader, hostContext);
                WeChatImageApi.installMarsCdnManagerHook(finder.marsCdnManagerClass,
                        message -> HLog.e("[Wx-enh:WechatApi] " + message));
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
            return hostContext.createPackageContext(BuildConfig.APPLICATION_ID,
                    Context.CONTEXT_IGNORE_SECURITY | Context.CONTEXT_INCLUDE_CODE);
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
