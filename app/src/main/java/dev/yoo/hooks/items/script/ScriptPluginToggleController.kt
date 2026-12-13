package dev.yoo.hooks.items.script

import android.content.Context
import android.os.Handler
import android.os.Looper
import dev.yoo.preferences.YooStorage
import dev.yoo.utils.HLog
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Settings-page work only; the runtime's synchronous management API remains unchanged. */
class ScriptPluginToggleController internal constructor(
    private val backend: Backend,
    private val worker: Executor,
    private val ui: Executor
) {
    data class Snapshot(
        val managedPlugins: List<ScriptPluginManager.ManagedPlugin> = emptyList(),
        val globalEnabled: Boolean = ScriptPluginSettings.DEFAULT_ENABLE,
        val pluginEnabled: Map<String, Boolean> = emptyMap(),
        val settingsPluginIds: Set<String> = emptySet(),
        val pluginRootPath: String = ""
    )

    data class State(
        val snapshot: Snapshot,
        val ready: Boolean,
        val loading: Boolean,
        val globalPending: Boolean,
        val pendingPluginIds: Set<String>
    )

    interface Listener {
        fun onState(state: State)
        fun onFailure(message: String, error: Throwable)
    }

    internal fun interface Subscription {
        fun unsubscribe()
    }

    internal interface Backend {
        fun subscribe(listener: () -> Unit): Subscription
        fun loadSnapshot(): Snapshot
        fun readEnabled(pluginId: String?): Boolean
        fun setGlobalEnabled(enabled: Boolean): Result<Unit>
        fun setPluginEnabled(pluginId: String, enabled: Boolean): Result<Unit>
    }

    private data class Pending(val generation: Long, val enabled: Boolean)
    private data class Failure(val message: String, val error: Throwable)

    private val lock = Any()
    private var listener: Listener? = null
    private var subscription: Subscription? = null
    private var started = false
    private var closed = false
    private var ready = false
    private var loading = true
    private var refreshNeeded = false
    private var refreshQueued = false
    private var generation = 0L
    private var snapshot = Snapshot()
    private var globalPending: Pending? = null
    private val pluginPending = LinkedHashMap<String, Pending>()
    private val failures = ArrayList<Failure>()

    /** Call from the page's UI lifecycle; subscribing itself may scan and wait for the runtime. */
    fun start(listener: Listener) {
        synchronized(lock) {
            check(!started && !closed) { "插件设置控制器已经启动或关闭" }
            started = true
            this.listener = listener
        }
        publish()
        worker.execute {
            if (synchronized(lock) { closed }) return@execute
            runCatching { backend.subscribe(::refresh) }.fold(
                onSuccess = { installed ->
                    val discard = synchronized(lock) {
                        if (closed) true else {
                            subscription = installed
                            false
                        }
                    }
                    if (discard) installed.unsubscribe()
                },
                onFailure = { fail("监听插件目录失败", it) }
            )
            refresh()
        }
    }

    /** Coalesce catalog bursts; each scan yields the worker to already queued user actions. */
    fun refresh() {
        val enqueue = synchronized(lock) {
            if (closed || !started) return
            refreshNeeded = true
            if (refreshQueued) false else {
                refreshQueued = true
                true
            }
        }
        if (enqueue) worker.execute(::refreshOnWorker)
    }

    fun setGlobalEnabled(enabled: Boolean): Boolean = submit(null, enabled)

    fun setPluginEnabled(pluginId: String, enabled: Boolean): Boolean = submit(pluginId, enabled)

    /** Release page callbacks immediately, without cancelling an accepted enable/disable. */
    fun close() {
        val installed = synchronized(lock) {
            if (closed) return
            closed = true
            listener = null
            failures.clear()
            refreshNeeded = false
            subscription.also { subscription = null }
        }
        installed?.unsubscribe()
    }

    private fun submit(pluginId: String?, enabled: Boolean): Boolean {
        val pending = synchronized(lock) {
            if (closed || !ready) return false
            if (pluginId == null) {
                if (globalPending != null || snapshot.globalEnabled == enabled) return false
            } else {
                if (pluginId in pluginPending || pluginId !in snapshot.pluginEnabled ||
                    snapshot.pluginEnabled[pluginId] == enabled
                ) return false
            }
            Pending(++generation, enabled).also {
                if (pluginId == null) globalPending = it else pluginPending[pluginId] = it
            }
        }
        // Android's UI executor runs inline on main, so the thumb/pending state changes now.
        publish()
        worker.execute { applyOnWorker(pluginId, pending) }
        return true
    }

    private fun refreshOnWorker() {
        synchronized(lock) {
            refreshQueued = false
            if (closed || !refreshNeeded) return
            refreshNeeded = false
        }
        runCatching { backend.loadSnapshot() }.fold(
            onSuccess = { loaded ->
                synchronized(lock) {
                    snapshot = loaded
                    ready = true
                    loading = false
                }
            },
            onFailure = {
                synchronized(lock) { loading = false }
                fail("读取插件列表失败", it)
            }
        )
        publish()
    }

    private fun applyOnWorker(pluginId: String?, pending: Pending) {
        val result = runCatching {
            if (pluginId == null) backend.setGlobalEnabled(pending.enabled).getOrThrow()
            else backend.setPluginEnabled(pluginId, pending.enabled).getOrThrow()
        }
        // No page callback or Activity is retained while lifecycle code runs, even after close().
        if (synchronized(lock) { closed }) {
            result.exceptionOrNull()?.let { fail(actionDescription(pluginId, pending.enabled), it) }
            return
        }
        // Absorb notifications emitted during the action into this one complete background read.
        synchronized(lock) { refreshNeeded = false }
        val loaded = runCatching { backend.loadSnapshot() }
        val actual = if (loaded.isFailure) runCatching { backend.readEnabled(pluginId) } else null
        synchronized(lock) {
            if (loaded.isSuccess) {
                snapshot = loaded.getOrThrow()
                ready = true
            } else if (actual?.isSuccess == true) {
                snapshot = if (pluginId == null) snapshot.copy(globalEnabled = actual.getOrThrow())
                else snapshot.copy(pluginEnabled = snapshot.pluginEnabled + (pluginId to actual.getOrThrow()))
            }
            loading = false
            // A queued result can settle only its own request, never another row or later choice.
            if (pluginId == null) {
                if (globalPending?.generation == pending.generation) globalPending = null
            } else if (pluginPending[pluginId]?.generation == pending.generation) {
                pluginPending.remove(pluginId)
            }
        }
        result.exceptionOrNull()?.let { fail(actionDescription(pluginId, pending.enabled), it) }
        loaded.exceptionOrNull()?.let { fail("刷新插件列表失败", it) }
        actual?.exceptionOrNull()?.let { fail("读取插件开关失败", it) }
        publish()
    }

    private fun actionDescription(pluginId: String?, enabled: Boolean): String {
        if (pluginId == null) return "切换插件总开关失败"
        val name = synchronized(lock) {
            snapshot.managedPlugins.firstOrNull { it.plugin.id == pluginId }?.plugin?.let {
                it.displayName ?: it.name.ifBlank { pluginId }
            } ?: pluginId
        }
        return "${if (enabled) "加载" else "关闭"}[$name]失败"
    }

    private fun fail(message: String, error: Throwable) {
        HLog.e("[Yoo:Script] $message: ${error.message}", error)
        synchronized(lock) { if (!closed) failures += Failure(message, error) }
    }

    private fun stateLocked(): State = State(
        snapshot = snapshot.copy(
            globalEnabled = globalPending?.enabled ?: snapshot.globalEnabled,
            pluginEnabled = snapshot.pluginEnabled + pluginPending.mapValues { it.value.enabled }
        ),
        ready = ready,
        loading = loading,
        globalPending = globalPending != null,
        pendingPluginIds = pluginPending.keys.toSet()
    )

    private fun publish() {
        // Queued deliveries capture only this controller, and read the latest desired state.
        ui.execute {
            synchronized(lock) {
                if (closed) return@execute
                val currentListener = listener ?: return@execute
                currentListener.onState(stateLocked())
                val currentFailures = failures.toList()
                failures.clear()
                currentFailures.forEach { currentListener.onFailure(it.message, it.error) }
            }
        }
    }

    companion object {
        // Shared by pages so leaving and re-entering cannot race two real lifecycle actions.
        private val worker = ThreadPoolExecutor(
            1, 1, 30L, TimeUnit.SECONDS, LinkedBlockingQueue(),
            { task -> Thread(task, "Yoo-Script-Settings").apply { isDaemon = true } }
        ).apply { allowCoreThreadTimeOut(true) }

        fun create(context: Context): ScriptPluginToggleController {
            val appContext = context.applicationContext ?: context
            val handler = Handler(Looper.getMainLooper())
            val ui = Executor { task ->
                if (Looper.myLooper() == Looper.getMainLooper()) task.run() else handler.post(task)
            }
            return ScriptPluginToggleController(RuntimeBackend(appContext), worker, ui)
        }
    }

    private class RuntimeBackend(private val context: Context) : Backend {
        override fun subscribe(listener: () -> Unit): Subscription {
            val installed = ScriptPluginRuntime.subscribePluginCatalog(context, listener)
            return Subscription { installed.unsubscribe() }
        }

        override fun loadSnapshot(): Snapshot {
            val managed = ScriptPluginManager.listForDisplay(context)
            val prefs = YooStorage.preferences(context, ScriptPluginSettings.PREFS_NAME)
            return Snapshot(
                managedPlugins = managed,
                globalEnabled = prefs.getBoolean(ScriptPluginSettings.KEY_ENABLE, ScriptPluginSettings.DEFAULT_ENABLE),
                pluginEnabled = managed.associate {
                    it.plugin.id to prefs.getBoolean(
                        ScriptPluginSettings.pluginEnableKey(it.plugin.id), ScriptPluginSettings.DEFAULT_PLUGIN_ENABLE
                    )
                },
                settingsPluginIds = managed.filter { ScriptPluginRuntime.canOpenSettings(it.plugin) }
                    .mapTo(LinkedHashSet()) { it.plugin.id },
                pluginRootPath = ScriptPluginRuntime.scriptDir(context).absolutePath
            )
        }

        override fun readEnabled(pluginId: String?): Boolean {
            val prefs = YooStorage.preferences(context, ScriptPluginSettings.PREFS_NAME)
            return if (pluginId == null) prefs.getBoolean(
                ScriptPluginSettings.KEY_ENABLE, ScriptPluginSettings.DEFAULT_ENABLE
            ) else prefs.getBoolean(
                ScriptPluginSettings.pluginEnableKey(pluginId), ScriptPluginSettings.DEFAULT_PLUGIN_ENABLE
            )
        }

        override fun setGlobalEnabled(enabled: Boolean): Result<Unit> =
            ScriptPluginRuntime.setGlobalEnabled(context, enabled)

        override fun setPluginEnabled(pluginId: String, enabled: Boolean): Result<Unit> =
            ScriptPluginRuntime.setPluginEnabled(context, pluginId, enabled)
    }
}
