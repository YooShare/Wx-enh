package dev.yoo.hooks.api.core;

import dev.yoo.hooks.api.contact.*;
import dev.yoo.hooks.api.conversation.*;
import dev.yoo.hooks.api.media.WeChatMediaApi;
import dev.yoo.hooks.api.message.*;
import dev.yoo.hooks.api.net.WeChatNetworkApi;
import dev.yoo.hooks.api.net.WeChatNetworkDispatcher;
import dev.yoo.hooks.api.payment.WeChatTransferApi;
import dev.yoo.hooks.api.runtime.*;
import dev.yoo.hooks.api.sns.WeChatSnsApi;
import dev.yoo.hooks.api.ui.WeChatActivityStartApi;
import dev.yoo.hooks.api.ui.WeChatChatPageApi;
import dev.yoo.hooks.api.ui.WeChatCurrentActivityApi;
import dev.yoo.hooks.api.ui.WeChatLifecycleApi;
import dev.yoo.hooks.api.ui.WeChatNotifyApi;
import dev.yoo.hooks.api.ui.WeChatUiApi;
import dev.yoo.event.Events;
import dev.yoo.hooks.core.DexInstallScheduler;
import dev.yoo.hooks.core.Feature;
import dev.yoo.hooks.core.FeatureContext;
import dev.yoo.hooks.core.HookRegistry;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

import dev.yoo.utils.HLog;

/**
 * 公共微信 API 初始化入口。
 */
public class WechatApiFeature implements Feature {
    public static final String ID = "wechat_api";
    private static final String TAG = "[Yoo:WechatApi]";
    private static final long FAILURE_LOG_INTERVAL_NS = 60_000_000_000L;
    private final Set<String> installedApiHooks = ConcurrentHashMap.newKeySet();
    private final Map<String, Long> failureLogAt = new ConcurrentHashMap<>();

    @FunctionalInterface
    private interface ApiInstaller {
        boolean install() throws Throwable;
    }

    @Override
    public String featureId() {
        return ID;
    }

    @Override
    public String name() {
        return "微信公共API";
    }

    @Override
    public boolean isEnabled(FeatureContext context) {
        return true;
    }

    @Override
    public void install(FeatureContext context) throws Throwable {
        installedApiHooks.clear();
        failureLogAt.clear();
        WeChatNetworkDispatcher dispatcher = new WeChatNetworkDispatcher(this::log);
        WeChatConfigApi configApi = new WeChatConfigApi(context.hostContext(), this::log);
        WeChatNetworkApi networkApi = new WeChatNetworkApi(dispatcher, this::log);
        WeChatDatabaseApi databaseApi = new WeChatDatabaseApi(context.dexFinder(), this::log);
        WeChatAccountApi accountApi = new WeChatAccountApi(
                context.hostContext(),
                context.hostClassLoader(),
                databaseApi,
                this::log);
        WeChatContactApi contactApi = new WeChatContactApi(databaseApi, context.dexFinder(), dispatcher, this::log);
        WeChatNotifyApi notifyApi = new WeChatNotifyApi(context.hostContext(), this::log);
        WeChatUiApi uiApi = new WeChatUiApi(context.hostContext(), notifyApi, this::log);
        WeChatMessageStoreApi messageStoreApi = new WeChatMessageStoreApi(
                databaseApi, accountApi, context.dexFinder(), this::log);
        WeChatMessageApi messageApi = new WeChatMessageApi(
                context.dexFinder(), dispatcher, accountApi, contactApi, messageStoreApi, context.eventBus(), this::log);
        WeChatLocalMessageApi localMessageApi = new WeChatLocalMessageApi(context.dexFinder(), this::log);
        WeChatConversationApi conversationApi = new WeChatConversationApi(
                databaseApi, contactApi, notifyApi, context.dexFinder(), this::log);
        WeChatUserApi userApi = new WeChatUserApi(accountApi, contactApi, this::log);
        WeChatChatroomApi chatroomApi = new WeChatChatroomApi(
                databaseApi, contactApi, context.dexFinder(), dispatcher, this::log);
        WeChatStorageApi storageApi = new WeChatStorageApi(databaseApi, this::log);
        WeChatMessageParseApi messageParseApi = new WeChatMessageParseApi();
        WeChatMessageEventApi messageEventApi = new WeChatMessageEventApi(
                context.dexFinder(), accountApi, messageParseApi, context.eventBus(), this::log);
        WeChatPermissionApi permissionApi = new WeChatPermissionApi();
        WeChatDatabaseListenerApi databaseListenerApi = new WeChatDatabaseListenerApi(
                context.dexFinder(), context.hostClassLoader(), this::log);
        WeChatCurrentActivityApi currentActivityApi = new WeChatCurrentActivityApi(this::log);
        WeChatMediaApi mediaApi = new WeChatMediaApi(
                context.hostContext(), context.dexFinder(), context.hostClassLoader(),
                context.dexKitBridge(), currentActivityApi, this::log);
        WeChatActivityStartApi activityStartApi = new WeChatActivityStartApi(this::log);
        WeChatMessageChangeApi messageChangeApi = new WeChatMessageChangeApi(
                databaseListenerApi, messageStoreApi, accountApi, this::log);
        WeChatConversationChangeApi conversationChangeApi = new WeChatConversationChangeApi(
                databaseListenerApi, conversationApi, this::log);
        WeChatContactChangeApi contactChangeApi = new WeChatContactChangeApi(
                databaseListenerApi, contactApi, this::log);
        WeChatChatroomChangeApi chatroomChangeApi = new WeChatChatroomChangeApi(
                databaseListenerApi, chatroomApi, this::log);
        WeChatLifecycleApi lifecycleApi = new WeChatLifecycleApi(this::log);
        WeChatDiagnosticsApi diagnosticsApi = new WeChatDiagnosticsApi(
                context.dexFinder(), this::log);
        WeChatTaskApi taskApi = new WeChatTaskApi(context.hostContext(), this::log);
        WeChatVersionApi versionApi = new WeChatVersionApi(
                context.hostContext(), context.hostClassLoader(), this::log);
        WeChatMessageObserveApi messageObserveApi = new WeChatMessageObserveApi(
                messageEventApi, messageChangeApi, messageParseApi, accountApi, this::log);
        WeChatChatPageApi chatPageApi = new WeChatChatPageApi(
                context.dexFinder(), currentActivityApi, lifecycleApi, activityStartApi, contactApi, this::log);
        WeChatTransferApi transferApi = new WeChatTransferApi(
                context.dexFinder(), dispatcher, this::log);
        WeChatVerifyUserApi verifyUserApi = new WeChatVerifyUserApi(
                context.dexFinder(), dispatcher, this::log);
        WeChatSnsApi snsApi = new WeChatSnsApi(
                context.hostContext(), context.dexFinder(), context.hostClassLoader(),
                context.dexKitBridge(), networkApi, accountApi, contactApi, context, this::log);
        Map<String, ApiInstaller> installers = new LinkedHashMap<>();
        installers.put("localMessages", checked(localMessageApi::ensureReady, localMessageApi::isAvailable));
        installers.put("network", () -> networkApi.installNetworkHook(context.dexFinder()) && dispatcher.hasNetworkHook());
        installers.put("messageEvent", checked(messageEventApi::installAddMsgHook, messageEventApi::isInstalled));
        installers.put("databaseWrapper", checked(context.dexFinder()::resolveDatabaseWrapperApi,
                () -> context.dexFinder().sqliteDbWrapperClass != null));
        installers.put("databaseChanges", checked(databaseListenerApi::install, databaseListenerApi::isOperational));
        installers.put("messageChanges", checked(messageChangeApi::install, messageChangeApi::isInstalled));
        // These three installers attach one subscription to the non-null listener supplied above.
        installers.put("conversationChanges", checked(conversationChangeApi::install, () -> true));
        installers.put("contactChanges", checked(contactChangeApi::install, () -> true));
        installers.put("chatroomChanges", checked(chatroomChangeApi::install, () -> true));
        installers.put("currentActivity", checked(currentActivityApi::install, currentActivityApi::isAvailable));
        installers.put("activityStart", checked(activityStartApi::install, activityStartApi::isAvailable));
        installers.put("lifecycle", checked(lifecycleApi::install, lifecycleApi::isAvailable));
        installers.put("messageObserve", checked(messageObserveApi::install,
                () -> messageEventApi.isInstalled() && messageChangeApi.isInstalled()));
        installers.put("chatPage", checked(chatPageApi::install, chatPageApi::isAvailable));
        // Cached/reflection-only bindings can be attempted immediately, under the shared DexKit gate.
        DexInstallScheduler.runDexKitTask(() -> installers.forEach(this::installApiHook));
        WeChatApis.init(messageApi, databaseApi, accountApi, contactApi,
                messageStoreApi, conversationApi, notifyApi, configApi, networkApi, userApi,
                chatroomApi, storageApi, messageParseApi, messageEventApi,
                localMessageApi, uiApi, mediaApi, permissionApi, databaseListenerApi,
                currentActivityApi, activityStartApi, messageChangeApi,
                conversationChangeApi, contactChangeApi, chatroomChangeApi,
                lifecycleApi, diagnosticsApi, taskApi, messageObserveApi, chatPageApi, versionApi,
                transferApi, verifyUserApi, snsApi);
        DexInstallScheduler.scheduleTask("wechat_api:warmup", "微信公共API预热",
                DexInstallScheduler.Stage.BRIDGE, 1000, () -> {
                    boolean scanned = installApiHook("warmupScan", () -> {
                        context.dexFinder().resolveAll();
                        if (!context.dexFinder().isWarmupComplete()) return false;
                        // Full scanning can add network candidates and the optional Pat target.
                        // Re-enter these per-method-idempotent APIs once, then remember their real result.
                        installedApiHooks.remove("network");
                        installedApiHooks.remove("messageEvent");
                        return true;
                    });
                    if (!scanned) return false;
                    // The barrier says all locators were attempted; it does not claim any API hook succeeded.
                    return installApiHook("dexReady", () -> {
                        DexInstallScheduler.markDexWarmupReady();
                        context.eventBus().post(new Events.DexReady());
                        return true;
                    });
                });
        installers.put("databaseResolve", () -> {
            if (!databaseApi.isAvailable()) context.dexFinder().resolveDatabaseApi();
            return databaseApi.isAvailable();
        });
        installers.put("snsInteraction", snsApi::warmupInteraction);
        installers.put("snsCachedPosts", snsApi::warmupCachedPosts);
        installers.put("snsPostObserver", snsApi::installPostObserver);
        int priority = -1000;
        for (Map.Entry<String, ApiInstaller> entry : installers.entrySet()) {
            String api = entry.getKey();
            ApiInstaller installer = entry.getValue();
            DexInstallScheduler.scheduleTask("wechat_api:" + api, "微信公共API补装: " + api,
                    DexInstallScheduler.Stage.WARMUP, priority++, () -> installApiHook(api, installer));
        }
        DexInstallScheduler.scheduleTask("wechat_api:private_conversation_mute", "私聊免打扰API补定位",
                DexInstallScheduler.Stage.WARMUP, 0, () -> installApiHook("privateConversationMute", () -> {
                    context.dexFinder().resolveConversationMuteApi();
                    return context.dexFinder().isPrivateConversationMuteApiReady();
                }));
    }

    @Override
    public void onDestroy(FeatureContext context) {
        WeChatTaskApi taskApi = WeChatApis.tasks();
        if (taskApi != null) taskApi.shutdown();
        WeChatApis.clear();
        installedApiHooks.clear();
        failureLogAt.clear();
    }

    private void log(String message) {
        if (isImportantLog(message)) {
            HLog.e(TAG + " " + message);
        }
    }

    private static ApiInstaller checked(Runnable install, BooleanSupplier ready) {
        return () -> {
            install.run();
            return ready.getAsBoolean();
        };
    }

    private synchronized boolean installApiHook(String name, ApiInstaller installer) {
        HookRegistry registry = HookRegistry.get();
        long generation = registry.installationGeneration();
        if (!registry.isInstallationGenerationActive(generation)) {
            throw new CancellationException("公共API安装代次已失效");
        }
        if (installedApiHooks.contains(name)) return true;
        try {
            boolean installed = installer.install();
            if (!registry.isInstallationGenerationActive(generation)) {
                throw new CancellationException("公共API安装代次已失效");
            }
            if (installed) installedApiHooks.add(name);
            else logFailure(name, null);
            return installed;
        } catch (Throwable error) {
            DexInstallScheduler.rethrowIfCancelled(error);
            logFailure(name, error);
            return false;
        }
    }

    private void logFailure(String name, Throwable error) {
        long now = System.nanoTime();
        String category = name + (error == null ? ":unready" : ":" + error.getClass().getName());
        Long previous = failureLogAt.get(category);
        if (previous != null && now - previous < FAILURE_LOG_INTERVAL_NS) return;
        failureLogAt.put(category, now);
        String message = TAG + " " + name + (error == null ? " API未就绪，等待有限补装" : " API安装失败");
        if (error == null) HLog.e(message);
        else HLog.e(message, error);
    }

    private boolean isImportantLog(String message) {
        if (message == null) return false;
        return message.contains("失败")
                || message.contains("异常")
                || message.contains("未找到")
                || message.contains("为空")
                || message.contains("不可用")
                || message.contains("未就绪")
                || message.contains("未解析")
                || message.contains("缺失")
                || message.contains("无合适")
                || message.contains("ERROR")
                || message.contains("error");
    }
}
