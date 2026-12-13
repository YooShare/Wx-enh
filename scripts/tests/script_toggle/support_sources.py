"""Explicit Android/runtime boundaries for the real production toggle controller."""


def all_sources():
    return {
        "android/content/Context.kt": r'''
package android.content
open class Context {
    open val applicationContext: Context? get() = this
}
interface SharedPreferences {
    fun getBoolean(key: String, defaultValue: Boolean): Boolean
}
''',
        "android/os/Looper.kt": r'''
package android.os
import java.util.concurrent.ConcurrentLinkedQueue
class Looper private constructor() {
    companion object {
        private val main = Looper()
        private val owner = Thread.currentThread()
        private val queue = ConcurrentLinkedQueue<Runnable>()
        @JvmStatic fun getMainLooper(): Looper = main
        @JvmStatic fun myLooper(): Looper? = if (Thread.currentThread() === owner) main else null
        fun post(task: Runnable) { queue += task }
        fun drain() { check(myLooper() === main); while (true) (queue.poll() ?: break).run() }
    }
}
class Handler(val looper: Looper) {
    fun post(task: Runnable): Boolean { Looper.post(task); return true }
}
''',
        "dev/yoo/preferences/YooStorage.kt": r'''
package dev.yoo.preferences
import android.content.Context
import android.content.SharedPreferences
import dev.yoo.hooks.items.script.Boundary
object YooStorage {
    fun preferences(context: Context, name: String): SharedPreferences {
        Boundary.record("preferences", context)
        return object : SharedPreferences {
            override fun getBoolean(key: String, defaultValue: Boolean): Boolean {
                Boundary.record("pref:$key", context)
                return Boundary.values[key] ?: defaultValue
            }
        }
    }
}
''',
        "dev/yoo/utils/HLog.kt": r'''
package dev.yoo.utils
import java.util.concurrent.CopyOnWriteArrayList
object HLog {
    val failures = CopyOnWriteArrayList<String>()
    fun e(message: String, error: Throwable?) { failures += message }
}
''',
        "dev/yoo/hooks/items/script/RuntimeBoundary.kt": r'''
package dev.yoo.hooks.items.script
import android.content.Context
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

object Boundary {
    val mainThread: Thread = Thread.currentThread()
    val records = CopyOnWriteArrayList<Pair<String, Context>>()
    val threads = CopyOnWriteArrayList<Thread>()
    val values = ConcurrentHashMap<String, Boolean>()
    val events = CopyOnWriteArrayList<String>()
    val listeners = CopyOnWriteArrayList<() -> Unit>()
    var subscribeEntered: CountDownLatch? = null
    var subscribeRelease: CountDownLatch? = null
    var actionEntered: CountDownLatch? = null
    var actionRelease: CountDownLatch? = null
    var actionFailure: Throwable? = null
    var snapshotFailure = false
    fun record(operation: String, context: Context) {
        check(Thread.currentThread() !== mainThread) { "Main-thread boundary: $operation" }
        records += operation to context
        threads += Thread.currentThread()
    }
    fun signal() { listeners.toList().forEach { it() } }
    fun waitAt(entered: CountDownLatch?, release: CountDownLatch?) {
        entered?.countDown()
        if (release != null) check(release.await(5, TimeUnit.SECONDS)) { "Boundary latch timeout" }
    }
    fun reset() {
        records.clear(); threads.clear(); values.clear(); events.clear(); listeners.clear()
        subscribeEntered = null; subscribeRelease = null; actionEntered = null; actionRelease = null
        actionFailure = null; snapshotFailure = false
    }
}

object ScriptPluginRuntime {
    data class ScriptPlugin(val id: String, val name: String, val displayName: String? = null)
    class PluginCatalogSubscription(private val listener: () -> Unit) {
        fun unsubscribe() { Boundary.listeners.remove(listener) }
    }
    fun subscribePluginCatalog(context: Context, listener: () -> Unit): PluginCatalogSubscription {
        Boundary.record("subscribe", context)
        Boundary.waitAt(Boundary.subscribeEntered, Boundary.subscribeRelease)
        Boundary.listeners += listener
        return PluginCatalogSubscription(listener)
    }
    fun canOpenSettings(plugin: ScriptPlugin): Boolean {
        check(Thread.currentThread() !== Boundary.mainThread) { "Main-thread settings source scan" }
        Boundary.events += "settings:${plugin.id}"
        return plugin.id == "A"
    }
    fun scriptDir(context: Context): File {
        Boundary.record("scriptDir", context)
        return File("synthetic-plugins")
    }
    fun setGlobalEnabled(context: Context, enabled: Boolean): Result<Unit> {
        Boundary.record("global:$enabled", context)
        return apply(null, enabled)
    }
    fun setPluginEnabled(context: Context, pluginId: String, enabled: Boolean): Result<Unit> {
        Boundary.record("plugin:$pluginId:$enabled", context)
        return apply(pluginId, enabled)
    }
    private fun apply(pluginId: String?, enabled: Boolean): Result<Unit> {
        Boundary.events += "begin:${pluginId ?: "global"}:$enabled"
        Boundary.waitAt(Boundary.actionEntered, Boundary.actionRelease)
        val failure = Boundary.actionFailure
        if (failure == null) Boundary.values[pluginId?.let(ScriptPluginSettings::pluginEnableKey)
            ?: ScriptPluginSettings.KEY_ENABLE] = enabled
        Boundary.events += "end:${pluginId ?: "global"}:$enabled"
        Boundary.signal()
        return if (failure == null) Result.success(Unit) else Result.failure(failure)
    }
}

object ScriptPluginManager {
    data class ManagedPlugin(val plugin: ScriptPluginRuntime.ScriptPlugin, val pinned: Boolean)
    fun listForDisplay(context: Context): List<ManagedPlugin> {
        Boundary.record("listForDisplay", context)
        check(!Boundary.snapshotFailure) { "synthetic snapshot read failure" }
        return listOf(ManagedPlugin(ScriptPluginRuntime.ScriptPlugin("A", "Alpha"), true),
            ManagedPlugin(ScriptPluginRuntime.ScriptPlugin("B", "Beta"), false))
    }
}
''',
    }
