package dev.yoo.hooks.items.chattime

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.View
import android.widget.TextView
import dev.yoo.compat.xposed.XC_MethodHook
import dev.yoo.event.Events
import dev.yoo.hooks.core.BaseFeature
import dev.yoo.hooks.core.DexInstallScheduler
import dev.yoo.hooks.core.FeatureContext
import dev.yoo.hooks.core.HookRegistry
import dev.yoo.preferences.YooStorage
import dev.yoo.utils.HLog
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.IdentityHashMap
import java.util.WeakHashMap
import java.util.concurrent.CancellationException

class ChatTimeStyleFeature : BaseFeature() {
    private var runtime: ChatTimeStyleRuntime? = null

    override fun featureId(): String = ID
    override fun name(): String = "会话时间样式"

    override fun onFeatureInit(context: FeatureContext) {
        registerSettingsProvider(ChatTimeStyleSettingsProvider())
    }

    override fun onFeatureInstall(context: FeatureContext) {
        runtime?.destroy()
        val target = ChatTimeStyleRuntime(context)
        runtime = target
        scheduleInstall(target)
        subscribe(Events.DexReady::class.java) { scheduleInstall(target) }
    }

    override fun onFeatureDestroy(context: FeatureContext) {
        runtime?.destroy()
        runtime = null
    }

    private fun scheduleInstall(target: ChatTimeStyleRuntime) {
        if (!target.isActive()) return
        // A new feature lifetime can reinstall even when the previous lifetime completed its task.
        DexInstallScheduler.schedule(target.schedulerKey, name()) { target.install() }
    }

    companion object {
        const val ID = "chat_time_style"
    }
}

internal class ChatTimeStyleRuntime(private val context: FeatureContext) {
    private data class BindFrame(val root: View, val outermost: Boolean, val createTime: Long?)
    private data class BoundTime(
        val owner: Any,
        val createTime: Long,
        val nativeText: CharSequence,
        val nativeVisibility: Int,
        val root: WeakReference<View>
    )

    private val registry = HookRegistry.get()
    private val generation = registry.installationGeneration()
    private val owner = Any()
    val schedulerKey = "${ChatTimeStyleFeature.ID}:$generation:${System.identityHashCode(owner)}"
    private val frameKey = "$schedulerKey:bind"
    private val lifecycleLock = Any()
    private val handles = linkedMapOf<Method, XC_MethodHook.Unhook>()
    private val locator = ChatTimeStyleLocator(context)
    private val prefs = YooStorage.preferences(context.hostContext(), ChatTimeStyleSettings.PREFS_NAME)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val bindDepth = ThreadLocal<IdentityHashMap<View, Int>>()
    @Volatile private var destroyed = false
    private var refreshQueued = false

    private val refreshTask = Runnable {
        synchronized(lifecycleLock) { refreshQueued = false }
        if (isActive()) ownedBindings().forEach { (view, bound) ->
            if (isCurrent(view, bound)) applyStyle(view, bound)
        }
    }
    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == ChatTimeStyleSettings.KEY_ENABLE ||
            key == ChatTimeStyleSettings.KEY_MODE || key == ChatTimeStyleSettings.KEY_TIME_FORMAT
        ) queueRefresh()
    }

    init { prefs.registerOnSharedPreferenceChangeListener(preferenceListener) }

    fun isActive(): Boolean = !destroyed && registry.isInstallationGenerationActive(generation)

    fun install(): Boolean {
        ensureActive()
        return try {
            val targets = locator.resolve()
            ensureActive()
            if (targets.isEmpty()) return false
            for (method in targets) {
                synchronized(lifecycleLock) {
                    ensureActive()
                    if (handles.containsKey(method)) return@synchronized
                    val handle: XC_MethodHook.Unhook? = registry.hook(method, bindHook())
                    if (handle == null) return false
                    if (handle.hookedMethod != method) {
                        registry.unhook(handle)
                        return false
                    }
                    handles[method] = handle
                }
            }
            synchronized(lifecycleLock) {
                ensureActive()
                targets.all(handles::containsKey)
            }
        } catch (error: Throwable) {
            DexInstallScheduler.rethrowIfCancelled(error)
            HLog.e("$TAG 安装会话时间样式失败: ${error.message}", error)
            false
        }
    }

    fun destroy() {
        val previous = synchronized(lifecycleLock) {
            if (destroyed) return
            destroyed = true
            mainHandler.removeCallbacks(refreshTask)
            refreshQueued = false
            handles.values.toList().also { handles.clear() }
        }
        prefs.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        previous.forEach { handle ->
            try { registry.unhook(handle) }
            catch (error: Throwable) { HLog.e("$TAG 卸载会话时间样式失败", error) }
        }
        val restore = Runnable {
            ownedBindings().forEach { (view, bound) -> restore(view, bound, remove = true) }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) restore.run() else mainHandler.post(restore)
    }

    private fun ensureActive() {
        if (!isActive() || Thread.currentThread().isInterrupted) {
            throw CancellationException("会话时间样式安装已取消")
        }
    }

    private fun bindHook(): XC_MethodHook = object : XC_MethodHook() {
        override fun beforeHookedMethod(param: MethodHookParam) {
            if (!isActive()) return
            val holder = param.args?.getOrNull(0) ?: return
            val root = ChatTimeStyleAccess.root(holder) ?: return
            val depths = bindDepth.get() ?: IdentityHashMap<View, Int>().also(bindDepth::set)
            val depth = depths[root] ?: 0
            depths[root] = depth + 1
            param.setObjectExtra(frameKey, BindFrame(root, depth == 0,
                if (depth == 0) ChatTimeStyleAccess.boundCreateTime(param.thisObject, param.args) else null))
            if (depth == 0) {
                // Restore before BOTH complete and payload binds, including recycled/hidden rows.
                ChatTimeStyleAccess.timeView(root, holder)?.let { view ->
                    synchronized(bindingLock) { bindings[view] }?.let { restore(view, it, remove = true) }
                }
            }
        }

        override fun afterHookedMethod(param: MethodHookParam) {
            val frame = param.getObjectExtra(frameKey) as? BindFrame ?: return
            param.setObjectExtra(frameKey, null)
            val depths = bindDepth.get()
            val depth = (depths?.get(frame.root) ?: 1) - 1
            if (depth <= 0) depths?.remove(frame.root) else depths?.set(frame.root, depth)
            if (depths.isNullOrEmpty()) bindDepth.remove()
            if (!frame.outermost || !isActive() || param.hasThrowable()) return
            val holder = param.args?.getOrNull(0) ?: return
            if (ChatTimeStyleAccess.root(holder) !== frame.root) return
            // Native bind may replace the root tag; only the CURRENT holder may own the time view.
            val timeView = ChatTimeStyleAccess.timeView(frame.root, holder) ?: return
            val timestamp = frame.createTime ?: return
            val bound = BoundTime(
                owner, timestamp, TextUtils.stringOrSpannedString(timeView.text ?: ""),
                timeView.visibility, WeakReference(frame.root)
            )
            synchronized(bindingLock) { bindings[timeView] = bound }
            applyStyle(timeView, bound)
        }
    }

    private fun queueRefresh() {
        synchronized(lifecycleLock) {
            if (!isActive() || refreshQueued) return
            refreshQueued = true
            mainHandler.post(refreshTask)
        }
    }

    private fun applyStyle(view: TextView, bound: BoundTime) {
        if (!isActive() || !isCurrent(view, bound)) return
        val enabled = try {
            prefs.getBoolean(ChatTimeStyleSettings.KEY_ENABLE, ChatTimeStyleSettings.DEFAULT_ENABLE)
        } catch (_: ClassCastException) { ChatTimeStyleSettings.DEFAULT_ENABLE }
        val mode = if (enabled) ChatTimeStyleSettings.normalizeMode(readString(
            ChatTimeStyleSettings.KEY_MODE, ChatTimeStyleSettings.DEFAULT_MODE
        )) else ChatTimeStyleSettings.MODE_ORIGINAL
        when (mode) {
            ChatTimeStyleSettings.MODE_HIDDEN -> {
                view.text = bound.nativeText
                view.visibility = View.GONE
            }
            ChatTimeStyleSettings.MODE_EVERY -> {
                view.text = formattedTime(bound)
                view.visibility = View.VISIBLE
            }
            ChatTimeStyleSettings.MODE_CUSTOM -> {
                view.text = if (bound.nativeVisibility == View.VISIBLE) formattedTime(bound) else bound.nativeText
                view.visibility = bound.nativeVisibility
            }
            else -> restore(view, bound, remove = false)
        }
    }

    private fun formattedTime(bound: BoundTime): String = ChatTimeStyleSettings.formatTime(
        bound.createTime, readString(ChatTimeStyleSettings.KEY_TIME_FORMAT, ChatTimeStyleSettings.DEFAULT_TIME_FORMAT)
    )

    private fun readString(key: String, default: String): String? = try { prefs.getString(key, default) }
        catch (_: ClassCastException) { default }

    private fun ownedBindings(): List<Pair<TextView, BoundTime>> = synchronized(bindingLock) {
        bindings.entries.filter { it.value.owner === owner }.map { it.key to it.value }
    }

    private fun isCurrent(view: TextView, bound: BoundTime): Boolean = synchronized(bindingLock) {
        bindings[view] === bound && bound.root.get()?.let { ChatTimeStyleAccess.withinRoot(view, it) } == true
    }

    private fun restore(view: TextView, bound: BoundTime, remove: Boolean) {
        synchronized(bindingLock) {
            // A queued old lifetime must never overwrite a newly rebound row.
            if (bindings[view] !== bound) return
            if (bound.root.get()?.let { ChatTimeStyleAccess.withinRoot(view, it) } == true) {
                view.text = bound.nativeText
                view.visibility = bound.nativeVisibility
            }
            if (remove) bindings.remove(view)
        }
    }

    private companion object {
        const val TAG = "[Yoo:ChatTimeStyle]"
        val bindingLock = Any()
        // Shared ownership lets a new lifetime restore/take over before an old queued cleanup runs.
        val bindings = WeakHashMap<TextView, BoundTime>()
    }
}
