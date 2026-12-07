package dev.yoo.hooks.items.gameemoji

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import dev.yoo.compat.GameEmojiContract
import dev.yoo.compat.GameEmojiSendToken
import dev.yoo.compat.xposed.XC_MethodHook
import dev.yoo.dexkit.GameEmojiLocator
import dev.yoo.event.Events
import dev.yoo.hooks.api.core.WeChatApis
import dev.yoo.hooks.core.BaseFeature
import dev.yoo.hooks.core.DexInstallScheduler
import dev.yoo.hooks.core.FeatureContext
import dev.yoo.hooks.core.HookRegistry
import dev.yoo.ui.miuix.VoiceForwardMiuixDialog
import dev.yoo.utils.KavaReflector
import java.lang.ref.WeakReference
import java.util.concurrent.CancellationException

class GameEmojiFeature : BaseFeature() {
    private var runtime: GameEmojiRuntime? = null
    override fun featureId() = ID
    override fun name() = "指定骰子猜拳"
    override fun onFeatureInit(context: FeatureContext) { registerSettingsProvider(GameEmojiSettingsProvider()) }
    override fun onFeatureInstall(context: FeatureContext) {
        runtime = GameEmojiRuntime(context, ::logError).also { it.schedule() }
        subscribe(Events.DexReady::class.java) { runtime?.schedule() }
    }
    override fun onFeatureDestroy(context: FeatureContext) { runtime?.close(); runtime = null }
    companion object { const val ID = "game_emoji_result" }
}

private class GameEmojiRuntime(private val context: FeatureContext, private val logger: (String, Throwable?) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val lock = Any()
    private val replaying = ThreadLocal<Boolean>()
    private val desired = ThreadLocal<Desired>()
    @Volatile private var closed = false
    @Volatile private var binding: GameEmojiLocator.Binding? = null
    private val hooks = ArrayList<XC_MethodHook.Unhook>()
    private var requested = ""
    private var active: ChoiceRequest? = null

    fun schedule() {
        if (closed) return
        val key = GameEmojiLocator.key(context)
        synchronized(lock) {
            if (closed || key.isBlank() || binding?.key == key || requested == key) return
            requested = key
        }
        DexInstallScheduler.schedule("${GameEmojiFeature.ID}:${System.identityHashCode(this)}:$key", "骰子猜拳") {
            if (closed) throw CancellationException("游戏表情功能已卸载")
            val found = GameEmojiLocator.resolve(context, key) ?: return@schedule false
            synchronized(lock) {
                if (closed) throw CancellationException("游戏表情功能已卸载")
                if (GameEmojiLocator.key(context) != key) return@synchronized false
                val expected = if (found.task == null) 2 else 3
                if (binding?.key == key && hooks.size == expected) return@synchronized true
                val registry = HookRegistry.get()
                hooks.forEach(registry::unhook); hooks.clear(); binding = null
                try {
                    hooks += registry.hook(found.manager, object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            if (!ready(found) || replaying.get() == true) return
                            val game = GameEmojiContract.identifierGame(param.args?.getOrNull(2) as? String)
                            if (game == 0) return
                            if (GameEmojiSettings.pickBeforeSendEnabled(context.hostContext())) {
                                choose(found, param, game, manager = true)
                            } else if (GameEmojiSettings.fixedResultEnabled(context.hostContext())) {
                                val copy = replacement(found, game, configured(game))
                                if (copy == null) { param.result = true; return }
                                param.setObjectExtra(SCOPE_PREVIOUS, desired.get())
                                param.setObjectExtra(SCOPE_ACTIVE, true)
                                desired.set(Desired(game, copy))
                            }
                        }
                        override fun afterHookedMethod(param: MethodHookParam) {
                            if (param.getObjectExtra(SCOPE_ACTIVE) != true) return
                            restoreDesired(param.getObjectExtra(SCOPE_PREVIOUS) as? Desired)
                        }
                    })
                    hooks += registry.hook(found.method, senderHook(found, task = false))
                    found.task?.let { hooks += registry.hook(it, senderHook(found, task = true)) }
                    binding = found
                    true
                } catch (failure: Throwable) {
                    hooks.forEach(registry::unhook); hooks.clear(); binding = null
                    DexInstallScheduler.rethrowIfCancelled(failure)
                    logger("游戏表情 Hook 安装失败 runtime=$key", failure)
                    false
                }
            }
        }
    }

    private fun ready(found: GameEmojiLocator.Binding): Boolean {
        if (closed || binding !== found) return false
        if (GameEmojiLocator.key(context) == found.key) return true
        schedule()
        return false
    }

    private fun senderHook(found: GameEmojiLocator.Binding, task: Boolean) = object : XC_MethodHook() {
        override fun beforeHookedMethod(param: MethodHookParam) {
            if (!ready(found)) return
            val planned = desired.get()
            if (replaying.get() == true && planned == null) return
            val original = param.args?.getOrNull(1) ?: return
            val game = found.layout.detect(original)
            if (game == 0) return
            // W performs another random catalogue lookup even for a result MD5. Apply only after that
            // lookup, at both verified final entrances. The async task captures this private object.
            if (planned != null && planned.game == game) {
                param.args[1] = planned.emoji
            } else if (GameEmojiSettings.pickBeforeSendEnabled(context.hostContext())) {
                if (task) {
                    // Native caller has a verified legacy fallback when this gate returns false.
                    // The legacy sender then owns the sole selector/replay for a direct task caller.
                    param.result = false
                } else choose(found, param, game)
            } else if (GameEmojiSettings.fixedResultEnabled(context.hostContext())) {
                val copy = replacement(found, game, configured(game))
                if (copy == null) param.result = if (task) true else null else param.args[1] = copy
            }
        }
    }

    private fun choose(found: GameEmojiLocator.Binding, param: XC_MethodHook.MethodHookParam, game: Int, manager: Boolean = false) {
        param.result = if (manager) true else null
        val activity = (WeChatApis.currentActivity()?.currentActivity() as? Activity)
            ?.takeUnless { it.isFinishing || it.isDestroyed } ?: return
        val request = ChoiceRequest(WeakReference(activity), GameEmojiSendToken(
            PendingSend(found, param.thisObject, param.args.copyOf().also {
                if (manager) it[0] = context.hostContext().applicationContext
            }, game, manager)
        ))
        synchronized(lock) {
            if (closed || active != null) { request.token.cancel(); request.activity.clear(); return }
            active = request
        }
        request.showTask = Runnable { show(request) }
        if (!main.post(request.showTask!!)) cancel(request)
    }

    private fun show(request: ChoiceRequest) {
        val pending = request.token.peek() ?: return
        val activity = request.activity.get()
        if (!current(request, pending) || activity == null || activity.isFinishing || activity.isDestroyed) {
            cancel(request); return
        }
        try {
            val callbacks = object : Application.ActivityLifecycleCallbacks {
                override fun onActivityDestroyed(owner: Activity) { if (request.activity.get() === owner) cancel(request) }
                override fun onActivityCreated(owner: Activity, state: Bundle?) = Unit
                override fun onActivityStarted(owner: Activity) = Unit
                override fun onActivityResumed(owner: Activity) = Unit
                override fun onActivityPaused(owner: Activity) = Unit
                override fun onActivityStopped(owner: Activity) = Unit
                override fun onActivitySaveInstanceState(owner: Activity, state: Bundle) = Unit
            }
            request.application = activity.application
            request.lifecycle = callbacks
            activity.application.registerActivityLifecycleCallbacks(callbacks)
            if (!current(request, pending) || activity.isFinishing || activity.isDestroyed) { cancel(request); return }
            val handle = VoiceForwardMiuixDialog.showChoices(
                activity = activity,
                title = if (pending.game == GameEmojiContract.DICE) "选择骰子点数" else "选择猜拳结果",
                summary = "",
                choices = GameEmojiContract.results(pending.game).map { it.label to "" },
                onSelected = { index -> select(request, index) },
                onDismiss = { dismissed(request) }
            )
            request.handle = handle
            if (!handle.isShowing() || !request.token.isPending) cancel(request)
        } catch (failure: Throwable) {
            cancel(request)
            DexInstallScheduler.rethrowIfCancelled(failure)
            logger("游戏表情选择器打开失败", failure)
        }
    }

    private fun dismissed(request: ChoiceRequest) {
        if (!request.token.isPending) return
        // showChoices dismisses first, then delivers selection on the next animation frame.
        val task = Runnable { cancel(request) }
        request.dismissTask = task
        val decor = request.activity.get()?.window?.decorView
        val weakDecor = WeakReference(decor)
        decor?.postOnAnimation { weakDecor.get()?.postOnAnimation(task) }
        // A detached window may never draw again. This fallback only releases, never sends.
        main.postDelayed(task, 1_000L)
    }

    private fun select(request: ChoiceRequest, index: Int) {
        val pending = synchronized(lock) {
            if (active !== request) return
            request.token.claim().also { active = null }
        } ?: return
        val activity = request.activity.get()
        val permitted = currentAfterClaim(pending) && activity != null && !activity.isFinishing && !activity.isDestroyed
        release(request)
        if (!permitted) return
        val result = GameEmojiContract.results(pending.game).getOrNull(index) ?: return
        val copy = replacement(pending.binding, pending.game, result.value) ?: return
        if (!currentAfterClaim(pending) || activity!!.isFinishing || activity.isDestroyed) return
        val previous = desired.get()
        if (pending.manager) desired.set(Desired(pending.game, copy)) else pending.args[1] = copy
        replaying.set(true)
        try {
            KavaReflector.invokeOrThrow(if (pending.manager) pending.binding.manager else pending.binding.method, pending.receiver, *pending.args)
        } catch (failure: Throwable) {
            DexInstallScheduler.rethrowIfCancelled(failure)
            logger("重新发送游戏表情失败 runtime=${pending.binding.key}", failure)
        } finally { replaying.remove(); restoreDesired(previous) }
    }

    private fun currentAfterClaim(pending: PendingSend): Boolean = !closed && binding === pending.binding &&
        GameEmojiLocator.key(context) == pending.binding.key && GameEmojiSettings.pickBeforeSendEnabled(context.hostContext())

    private fun current(request: ChoiceRequest, pending: PendingSend): Boolean = synchronized(lock) {
        active === request && currentAfterClaim(pending)
    }

    private fun replacement(found: GameEmojiLocator.Binding, game: Int, value: Int): Any? = try {
        found.nativeResult(game, value).also { if (it == null) logger("原生游戏表情结果校验失败 runtime=${found.key}", null) }
    } catch (failure: Throwable) {
        DexInstallScheduler.rethrowIfCancelled(failure)
        logger("读取原生游戏表情结果失败 runtime=${found.key}", failure)
        null
    }

    private fun configured(game: Int) = if (game == GameEmojiContract.DICE)
        GameEmojiSettings.diceResult(context.hostContext()) else GameEmojiSettings.rpsResult(context.hostContext())

    private fun restoreDesired(previous: Desired?) { if (previous == null) desired.remove() else desired.set(previous) }

    private fun cancel(request: ChoiceRequest) {
        synchronized(lock) { request.token.cancel(); if (active === request) active = null }
        release(request)
    }

    private fun release(request: ChoiceRequest) {
        request.showTask?.let(main::removeCallbacks); request.showTask = null
        request.dismissTask?.let(main::removeCallbacks); request.dismissTask = null
        val handle = request.handle.also { request.handle = null }
        val application = request.application.also { request.application = null }
        val lifecycle = request.lifecycle.also { request.lifecycle = null }
        request.activity.clear()
        val cleanup = Runnable {
            try { if (application != null && lifecycle != null) application.unregisterActivityLifecycleCallbacks(lifecycle) }
            catch (failure: Throwable) { logger("释放游戏表情生命周期监听失败", failure) }
            try { handle?.close() } catch (failure: Throwable) { logger("关闭游戏表情选择器失败", failure) }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) cleanup.run() else main.post(cleanup)
    }

    fun close() {
        val pending = synchronized(lock) {
            closed = true; binding = null; requested = ""
            hooks.forEach(HookRegistry.get()::unhook); hooks.clear()
            active.also { active = null; it?.token?.cancel() }
        }
        pending?.let(::release)
    }

    private data class Desired(val game: Int, val emoji: Any)
    private data class PendingSend(val binding: GameEmojiLocator.Binding, val receiver: Any?, val args: Array<Any?>, val game: Int, val manager: Boolean)
    private class ChoiceRequest(val activity: WeakReference<Activity>, val token: GameEmojiSendToken<PendingSend>) {
        var handle: VoiceForwardMiuixDialog.DialogHandle? = null
        var showTask: Runnable? = null
        var dismissTask: Runnable? = null
        var application: Application? = null
        var lifecycle: Application.ActivityLifecycleCallbacks? = null
    }
    companion object {
        private const val SCOPE_PREVIOUS = "dev.yoo.game.scope.previous.v2"
        private const val SCOPE_ACTIVE = "dev.yoo.game.scope.active.v2"
    }
}
