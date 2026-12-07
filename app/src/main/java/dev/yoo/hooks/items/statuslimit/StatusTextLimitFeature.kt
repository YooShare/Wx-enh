package dev.yoo.hooks.items.statuslimit

import android.content.Context
import dev.yoo.compat.StatusTextContract
import dev.yoo.compat.xposed.XC_MethodHook
import dev.yoo.dexkit.StatusTextLocator
import dev.yoo.event.Events
import dev.yoo.hooks.core.BaseFeature
import dev.yoo.hooks.core.DexInstallScheduler
import dev.yoo.hooks.core.FeatureContext
import dev.yoo.hooks.core.HookRegistry
import dev.yoo.preferences.YooStorage
import dev.yoo.utils.HLog
import dev.yoo.utils.KavaReflector
import java.util.concurrent.CancellationException

class StatusTextLimitFeature : BaseFeature() {
    private var runtime: StatusTextRuntime? = null
    override fun featureId() = ID
    override fun name() = "解除状态词长度限制"
    override fun onFeatureInit(context: FeatureContext) { registerSettingsProvider(StatusTextLimitSettingsProvider()) }
    override fun onFeatureInstall(context: FeatureContext) {
        runtime = StatusTextRuntime(context).also { it.schedule() }
        subscribe(Events.DexReady::class.java) { runtime?.schedule() }
    }
    override fun onFeatureDestroy(context: FeatureContext) { runtime?.close(); runtime = null }

    companion object {
        const val ID = "status_text_limit"
        @JvmStatic fun isEnabled(context: Context?): Boolean = context != null && YooStorage.preferences(
            context, StatusTextLimitSettings.PREFS_NAME
        ).getBoolean(StatusTextLimitSettings.KEY_ENABLE, StatusTextLimitSettings.DEFAULT_ENABLE)
    }
}

private class StatusTextRuntime(private val context: FeatureContext) {
    private val lock = Any()
    @Volatile private var closed = false
    @Volatile private var binding: StatusTextLocator.Binding? = null
    private var hook: XC_MethodHook.Unhook? = null
    private var requested = ""

    fun schedule() {
        if (closed) return
        val key = StatusTextLocator.key(context)
        synchronized(lock) {
            if (closed || key.isBlank() || binding?.key == key || requested == key) return
            requested = key
        }
        DexInstallScheduler.schedule("${StatusTextLimitFeature.ID}:${System.identityHashCode(this)}:$key", "状态词长度") {
            if (closed) throw CancellationException("状态词功能已卸载")
            val found = StatusTextLocator.resolve(context, key) ?: return@schedule false
            synchronized(lock) {
                if (closed) throw CancellationException("状态词功能已卸载")
                if (StatusTextLocator.key(context) != key) return@synchronized false
                if (binding?.key == key && hook != null) return@synchronized true
                val registry = HookRegistry.get()
                registry.unhook(hook); hook = null; binding = null
                val installed = registry.hook(found.method, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (closed || binding !== found || !StatusTextLimitFeature.isEnabled(context.hostContext())) return
                        if (StatusTextLocator.key(context) != found.key) { schedule(); return }
                        val activity = KavaReflector.readField(found.owner, param.thisObject) ?: return
                        if (activity.javaClass !== found.owner.type) return
                        val old = KavaReflector.readField(found.limit, activity) as? Int ?: return
                        // No value-based field search. This is the sole int read by the certified watcher.
                        if (old != 10 && old != StatusTextContract.EXPANDED_LIMIT) return
                        if (KavaReflector.writeField(found.limit, activity, StatusTextContract.EXPANDED_LIMIT)) {
                            param.setObjectExtra(RESTORE, Restore(found, activity, old))
                        } else HLog.e("[Yoo:StatusText] 扩展状态词长度失败 runtime=${found.key}")
                    }
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val restore = param.getObjectExtra(RESTORE) as? Restore ?: return
                        param.setObjectExtra(RESTORE, null)
                        // after runs for both successful and throwing host callbacks, even after toggling off.
                        if (!KavaReflector.writeField(restore.binding.limit, restore.activity, restore.value)) {
                            HLog.e("[Yoo:StatusText] 恢复状态词原生长度失败 runtime=${restore.binding.key}")
                        }
                    }
                })
                hook = installed
                binding = found
                true
            }
        }
    }

    fun close() = synchronized(lock) {
        closed = true
        binding = null
        requested = ""
        HookRegistry.get().unhook(hook)
        hook = null
    }

    private data class Restore(val binding: StatusTextLocator.Binding, val activity: Any, val value: Int)
    companion object { private const val RESTORE = "dev.yoo.status.limit.restore.v1" }
}
