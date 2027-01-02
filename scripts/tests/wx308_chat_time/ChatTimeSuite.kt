package dev.yoo.hooks.items.chattime

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.tencent.mm.storage.Message
import com.tencent.mm.ui.chatting.viewitems.Holder
import com.tencent.mm.view.recyclerview.WxRecyclerAdapter
import dev.yoo.compat.xposed.XposedBridge
import dev.yoo.dexkit.DexMethodCache
import dev.yoo.hooks.api.runtime.WeChatVersionApi
import dev.yoo.hooks.core.DexInstallScheduler
import dev.yoo.hooks.core.FeatureContext
import dev.yoo.hooks.core.HookRegistry
import dev.yoo.preferences.YooStorage
import dev.yoo.test.MemoryPrefs
import dev.yoo.utils.HLog
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.result.MethodData
import org.luckypray.dexkit.result.UsingFieldData
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.CancellationException

open class RecyclerHolder(@JvmField val itemView: ViewGroup)
class RenamedCarrier(@JvmField val changed: Message)
class RenamedItem(@JvmField val unrelatedName: RenamedCarrier)
class AmbiguousItem(@JvmField val first: Message, @JvmField val second: Message)
class UnrelatedDate(@JvmField val time: Long)
open class NativeBinder(@JvmField val renamedAdapter: WxRecyclerAdapter = WxRecyclerAdapter()) {
    fun renamed(holder: RecyclerHolder, item: Any, position: Int, kind: Int, payload: Boolean, changes: List<*>) {}
}
class ParallelBinder(@JvmField val anotherAdapter: WxRecyclerAdapter = WxRecyclerAdapter()) {
    fun second(holder: RecyclerHolder, item: Any, position: Int, kind: Int, payload: Boolean, changes: List<*>) {}
}
class NoiseBinder(@JvmField val unrelated: WxRecyclerAdapter = WxRecyclerAdapter()) {
    fun noise(holder: RecyclerHolder, item: Any, position: Int, kind: Int, payload: Boolean, changes: List<*>) {}
}
private data class Row(val root: ViewGroup, val time: TextView, val recycler: RecyclerHolder)
private data class Env(val bridge: DexKitBridge, val context: FeatureContext, val method: Method)
private const val TS = 1_735_787_045_000L
private var checks = 0
private val runtimes = mutableListOf<ChatTimeStyleRuntime>()

private fun metadata(method: Method, nativeField: Boolean = true): MethodData = MethodData(
    method, "MicroMsg.MvvmChattingItem", "[onBindView] finish position:"
).also { if (nativeField) it.fields += UsingFieldData(Holder::class.java.getField("timeTV")) }
private fun method(type: Class<*>, name: String) = type.getDeclaredMethod(
    name, RecyclerHolder::class.java, Any::class.java, Int::class.javaPrimitiveType,
    Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType, List::class.java
)
private fun env(): Env {
    val bridge = DexKitBridge()
    val method = method(NativeBinder::class.java, "renamed")
    bridge.entries += metadata(method)
    val context = FeatureContext(Context(), NativeBinder::class.java.classLoader, bridge)
    return Env(bridge, context, method)
}
private fun runtime(e: Env) = ChatTimeStyleRuntime(e.context).also { runtimes += it }
private fun row(): Row {
    val root = ViewGroup()
    val time = TextView()
    root.add(time)
    root.tag = Holder().also { it.timeTV = time }
    return Row(root, time, RecyclerHolder(root))
}
private fun prefs(e: Env) = YooStorage.preferences(e.context.hostContext(), ChatTimeStyleSettings.PREFS_NAME)
private fun mode(e: Env, value: String) { prefs(e).edit().putString(ChatTimeStyleSettings.KEY_MODE, value).apply() }
private fun gate(block: () -> Boolean): Boolean {
    var result = false
    DexInstallScheduler.runDexKitTask { result = block() }
    return result
}
private fun bind(e: Env, row: Row, text: String = "native", visibility: Int = View.VISIBLE,
                 timestamp: Long = TS, payload: Boolean = false, write: Boolean = true,
                 item: Any = RenamedItem(RenamedCarrier(Message(timestamp, 1))),
                 native: (() -> Unit)? = null, nativeOwner: NativeBinder = NativeBinder()) {
    XposedBridge.call(e.method, nativeOwner, arrayOf(row.recycler, item, 0, 1, payload,
        if (payload) listOf("content") else emptyList<String>())) {
        if (write) { row.time.text = text; row.time.visibility = visibility }
        native?.invoke()
        null
    }
}
private fun expectTime(row: Row, text: String, visibility: Int) {
    check(row.time.text.toString() == text) { "text=${row.time.text}, expected=$text" }
    check(row.time.visibility == visibility) { "visibility=${row.time.visibility}, expected=$visibility" }
}
private fun formatted(time: Long = TS) = ChatTimeStyleSettings.formatTime(time, "yyyy-MM-dd HH:mm:ss", Locale.US)
private fun test(name: String, action: () -> Unit) {
    try { action(); checks++; println("PASS $name") }
    finally {
        runtimes.forEach { it.destroy() }; runtimes.clear()
        HookRegistry.get().unhookAll(); DexInstallScheduler.cancelAll()
        Handler.flush(); Handler.reset(); XposedBridge.reset(); YooStorage.reset(); HLog.reset()
        WeChatVersionApi.runtime = "unknown-host|patch-a"
    }
}

fun main() {
    TimeZone.setDefault(TimeZone.getTimeZone("UTC")); Locale.setDefault(Locale.US)
    test("all upstream settings and invalid format fallback") {
        check(ChatTimeStyleSettings.LEGACY_FEATURE_ID == "chat_time_style")
        check(ChatTimeStyleSettings.DEFAULT_ENABLE && ChatTimeStyleSettings.DEFAULT_MODE == "original")
        check(listOf("original", "custom", "every", "hidden").all { ChatTimeStyleSettings.normalizeMode(it) == it })
        check(ChatTimeStyleSettings.normalizeMode("bad") == "original")
        for (p in listOf("", " ", "illegal[", "'", "y".repeat(513))) {
            check(ChatTimeStyleSettings.formatTime(TS, p, Locale.US) == formatted())
        }
        check(ChatTimeStyleSettings.formatTime(TS, "HH:mm", Locale.US) == "03:04")
    }
    test("legacy global enable migration preserves local choices and runs once") {
        val enabled = MemoryPrefs()
        enabled.edit().putBoolean(ChatTimeStyleSettings.KEY_ENABLE, false)
            .putString(ChatTimeStyleSettings.KEY_MODE, ChatTimeStyleSettings.MODE_CUSTOM)
            .putString(ChatTimeStyleSettings.KEY_TIME_FORMAT, "HH:mm").apply()
        ChatTimeStyleSettings.migrateLegacyGlobalEnable(enabled, legacyEnabled = true)
        check(!enabled.getBoolean(ChatTimeStyleSettings.KEY_ENABLE, true))
        check(enabled.getString(ChatTimeStyleSettings.KEY_MODE, "") == ChatTimeStyleSettings.MODE_CUSTOM)
        check(enabled.getString(ChatTimeStyleSettings.KEY_TIME_FORMAT, "") == "HH:mm")
        check(enabled.getBoolean(ChatTimeStyleSettings.KEY_MERGED_GLOBAL_MIGRATED, false))

        val disabled = MemoryPrefs()
        disabled.edit().putBoolean(ChatTimeStyleSettings.KEY_ENABLE, true)
            .putString(ChatTimeStyleSettings.KEY_MODE, ChatTimeStyleSettings.MODE_EVERY).apply()
        ChatTimeStyleSettings.migrateLegacyGlobalEnable(disabled, legacyEnabled = false)
        check(!disabled.getBoolean(ChatTimeStyleSettings.KEY_ENABLE, true))
        check(disabled.getString(ChatTimeStyleSettings.KEY_MODE, "") == ChatTimeStyleSettings.MODE_EVERY)
        disabled.edit().putBoolean(ChatTimeStyleSettings.KEY_ENABLE, true).apply()
        ChatTimeStyleSettings.migrateLegacyGlobalEnable(disabled, legacyEnabled = false)
        check(disabled.getBoolean(ChatTimeStyleSettings.KEY_ENABLE, false))

        val untouched = MemoryPrefs()
        ChatTimeStyleSettings.migrateLegacyGlobalEnable(untouched, legacyEnabled = true)
        check(untouched.getBoolean(ChatTimeStyleSettings.KEY_ENABLE, true))
        check(untouched.getBoolean(ChatTimeStyleSettings.KEY_MERGED_GLOBAL_MIGRATED, false))
    }
    test("unknown host uses complete binder set and strict business evidence") {
        val e = env()
        val parallel = method(ParallelBinder::class.java, "second")
        e.bridge.entries += metadata(parallel)
        e.bridge.entries += metadata(method(NoiseBinder::class.java, "noise"), nativeField = false)
        val r = runtime(e)
        check(gate(r::install)); check(HookRegistry.get().size() == 2); check(e.bridge.queries == 1)
        check(gate(r::install)); check(HookRegistry.get().size() == 2); check(e.bridge.queries == 1)
    }
    test("original rows are retained for immediate enable and all four modes") {
        val e = env(); val r = runtime(e); check(gate(r::install)); val row = row()
        bind(e, row); expectTime(row, "native", View.VISIBLE)
        mode(e, "custom"); Handler.flush(); expectTime(row, formatted(), View.VISIBLE)
        mode(e, "hidden"); Handler.flush(); expectTime(row, "native", View.GONE)
        mode(e, "every"); Handler.flush(); expectTime(row, formatted(), View.VISIBLE)
        mode(e, "original"); Handler.flush(); expectTime(row, "native", View.VISIBLE)
        mode(e, "every"); Handler.flush()
        prefs(e).edit().putBoolean(ChatTimeStyleSettings.KEY_ENABLE, false).apply(); Handler.flush()
        expectTime(row, "native", View.VISIBLE)
        prefs(e).edit().putBoolean(ChatTimeStyleSettings.KEY_ENABLE, true).apply(); Handler.flush()
        expectTime(row, formatted(), View.VISIBLE)
    }
    test("custom preserves native interval and every opens each hidden time") {
        val e = env(); mode(e, "custom"); val r = runtime(e); check(gate(r::install)); val row = row()
        bind(e, row, "native hidden", View.GONE); expectTime(row, "native hidden", View.GONE)
        mode(e, "every"); Handler.flush(); expectTime(row, formatted(), View.VISIBLE)
        mode(e, "original"); Handler.flush(); expectTime(row, "native hidden", View.GONE)
    }
    test("complete recycling restores previous native state before a new row") {
        val e = env(); mode(e, "every"); val r = runtime(e); check(gate(r::install)); val row = row()
        bind(e, row, "first native", View.GONE)
        bind(e, row, "second native", View.VISIBLE, TS + 60_000)
        expectTime(row, formatted(TS + 60_000), View.VISIBLE)
        mode(e, "original"); Handler.flush(); expectTime(row, "second native", View.VISIBLE)
    }
    test("payload without native time writes never captures styled text or visibility") {
        val e = env(); mode(e, "every"); val r = runtime(e); check(gate(r::install)); val row = row()
        bind(e, row, "native hidden", View.GONE)
        bind(e, row, payload = true, write = false)
        mode(e, "original"); Handler.flush(); expectTime(row, "native hidden", View.GONE)
        mode(e, "hidden"); Handler.flush()
        bind(e, row, "payload native", View.VISIBLE, payload = true)
        mode(e, "custom"); Handler.flush(); expectTime(row, formatted(), View.VISIBLE)
    }
    test("latest configuration wins queued work and invalid imported value types recover") {
        val e = env(); val r = runtime(e); check(gate(r::install)); val row = row(); bind(e, row)
        mode(e, "every"); mode(e, "hidden"); mode(e, "original"); Handler.flush()
        expectTime(row, "native", View.VISIBLE)
        mode(e, "every"); prefs(e).edit().putString(ChatTimeStyleSettings.KEY_TIME_FORMAT, "HH:mm").apply()
        Handler.flush(); expectTime(row, "03:04", View.VISIBLE)
        prefs(e).edit().putInt(ChatTimeStyleSettings.KEY_TIME_FORMAT, 1).apply(); Handler.flush()
        expectTime(row, formatted(), View.VISIBLE)
        prefs(e).edit().putInt(ChatTimeStyleSettings.KEY_MODE, 2).apply(); Handler.flush()
        expectTime(row, "native", View.VISIBLE)
    }
    test("structural renamed carriers, zero local id and seconds timestamps") {
        val e = env(); mode(e, "every"); val r = runtime(e); check(gate(r::install)); val row = row()
        bind(e, row, item = RenamedItem(RenamedCarrier(Message(TS / 1000, 0))))
        expectTime(row, formatted(), View.VISIBLE)
        bind(e, row, "unrelated", item = UnrelatedDate(TS)); expectTime(row, "unrelated", View.VISIBLE)
        bind(e, row, "ambiguous", item = AmbiguousItem(Message(TS, 1), Message(TS+1, 2)))
        expectTime(row, "ambiguous", View.VISIBLE)
    }
    test("native adapter snapshot wins stale item arguments during payload") {
        val e = env(); mode(e, "every"); val r = runtime(e); check(gate(r::install)); val row = row()
        val adapter = object : WxRecyclerAdapter() {
            override fun getData(): List<*> = listOf(RenamedItem(RenamedCarrier(Message(TS + 60_000, 2))))
        }
        bind(e, row, payload = true, nativeOwner = NativeBinder(adapter))
        expectTime(row, formatted(TS + 60_000), View.VISIBLE)
        val unrelated = object : WxRecyclerAdapter() { override fun getData(): List<*> = listOf(UnrelatedDate(TS)) }
        bind(e, row, "unresolved actual", nativeOwner = NativeBinder(unrelated))
        expectTime(row, "unresolved actual", View.VISIBLE)
    }
    test("current holder tag replaces old holder and detached roots still restore") {
        val e = env(); mode(e, "every"); val r = runtime(e); check(gate(r::install)); val row = row()
        bind(e, row, "first", View.GONE)
        val replacement = TextView(); row.root.add(replacement)
        bind(e, row, write = false, native = {
            row.root.tag = Holder().also { it.timeTV = replacement }
            replacement.text = "second"; replacement.visibility = View.GONE
        })
        expectTime(row, "first", View.GONE)
        check(replacement.text == formatted() && replacement.visibility == View.VISIBLE)
        r.destroy(); Handler.flush()
        check(replacement.text == "second" && replacement.visibility == View.GONE)
    }
    test("nested binds apply only at outer return; native exceptions remain native") {
        val e = env(); mode(e, "every"); val r = runtime(e); check(gate(r::install)); val row = row()
        bind(e, row, native = { bind(e, row, "nested native", View.GONE) })
        mode(e, "original"); Handler.flush(); expectTime(row, "nested native", View.GONE)
        mode(e, "every"); Handler.flush()
        val failure = IllegalStateException("native failure")
        try { bind(e, row, write = false, native = { throw failure }); error("missing native failure") }
        catch (actual: IllegalStateException) { check(actual === failure) }
        expectTime(row, "nested native", View.GONE)
    }
    test("whole descriptor cache hits do not query; patch, loader and poison invalidate") {
        val e = env(); val first = runtime(e); check(gate(first::install)); first.destroy()
        check(gate(runtime(e)::install)); check(e.bridge.queries == 1)
        runtimes.last().destroy(); WeChatVersionApi.runtime = "unknown-host|patch-b"
        check(gate(runtime(e)::install)); check(e.bridge.queries == 2); runtimes.last().destroy()
        val cache = DexMethodCache.prefs(e.context.hostContext(), "Yoo_chat_time_style_method_cache")
        cache.all.keys.forEach { cache.edit().putString(it, "Lno/such/Type;->missing()V").apply() }
        check(gate(runtime(e)::install)); check(e.bridge.queries == 3); runtimes.last().destroy()
        val child = object : ClassLoader(e.context.hostClassLoader()) {}
        val changed = Env(e.bridge, FeatureContext(e.context.hostContext(), child, e.bridge), e.method)
        check(gate(runtime(changed)::install)); check(e.bridge.queries == 4)
    }
    test("partial hook failure returns false and bounded retry adds only missing hooks") {
        val e = env(); val second = method(ParallelBinder::class.java, "second")
        e.bridge.entries += metadata(second); XposedBridge.fail += second
        val r = runtime(e); check(!gate(r::install)); check(HookRegistry.get().size() == 1)
        XposedBridge.fail.clear(); check(gate(r::install)); check(HookRegistry.get().size() == 2)
        check(e.bridge.queries == 1)
    }
    test("runtime change during scan never saves stale results") {
        val e = env(); val r = runtime(e)
        e.bridge.onQuery = Runnable { WeChatVersionApi.runtime = "unknown-host|new-patch" }
        check(!gate(r::install)); check(HookRegistry.get().size() == 0)
        e.bridge.onQuery = null; check(gate(r::install)); check(e.bridge.queries == 2)
    }
    test("direct and reflection-wrapped installation cancellation propagates") {
        val e = env(); val r = runtime(e)
        e.bridge.failure = RuntimeException(InvocationTargetException(CancellationException("stop")))
        try { gate(r::install); error("cancel swallowed") } catch (_: CancellationException) {}
        check(HookRegistry.get().size() == 0)
    }
    test("destroy during scan and generation invalidation prevent late hooks") {
        val e = env(); val r = runtime(e); e.bridge.onQuery = Runnable { r.destroy() }
        try { gate(r::install); error("destroy swallowed") } catch (_: CancellationException) {}
        check(HookRegistry.get().size() == 0)
        e.bridge.onQuery = null; val next = runtime(e); check(gate(next::install))
        HookRegistry.get().unhookAll()
        try { gate(next::install); error("generation swallowed") } catch (_: CancellationException) {}
        val fresh = runtime(e); check(gate(fresh::install)); check(HookRegistry.get().size() == 1)
    }
    test("destroy clears listeners/hooks and old queued restore cannot overwrite reinstall") {
        val e = env(); mode(e, "every"); val first = runtime(e); check(gate(first::install)); val row = row()
        bind(e, row, "old native", View.GONE)
        Looper.offMain { first.destroy() }
        check(prefs(e).listenerCount() == 0 && HookRegistry.get().size() == 0)
        val next = runtime(e); check(gate(next::install)); bind(e, row, "new native", View.VISIBLE, TS + 60_000)
        Handler.flush(); expectTime(row, formatted(TS + 60_000), View.VISIBLE)
        next.destroy(); Handler.flush(); expectTime(row, "new native", View.VISIBLE)
    }
    test("real scheduler fills initial miss and reinstalls a fresh feature lifetime") {
        val e = env(); e.bridge.entries.clear(); DexInstallScheduler.markDexBridgeReady()
        val feature = runtime(e)
        DexInstallScheduler.schedule(feature.schedulerKey, "会话时间样式") { feature.install() }
        Handler.awaitDelayed(); e.bridge.entries += metadata(e.method)
        check(Handler.nextDelayed()); XposedBridge.awaitHooks(1)
        feature.destroy(); check(HookRegistry.get().size() == 0)
        val next = runtime(e)
        DexInstallScheduler.schedule(next.schedulerKey, "会话时间样式") { next.install() }
        XposedBridge.awaitHooks(1); next.destroy()
    }
    test("real scheduler exhausts its retry budget and releases destroyed work") {
        val e = env(); e.bridge.entries.clear(); DexInstallScheduler.markDexBridgeReady()
        val feature = runtime(e)
        DexInstallScheduler.schedule(feature.schedulerKey, "会话时间样式") { feature.install() }
        repeat(6) { Handler.awaitDelayed(); check(Handler.nextDelayed()) }
        HLog.awaitMessage("多次安装失败")
        check(e.bridge.queries == 7 && Handler.delayedCount() == 0)
        feature.destroy()
        val next = runtime(e)
        DexInstallScheduler.schedule(next.schedulerKey, "会话时间样式") { next.install() }; Handler.awaitDelayed()
        next.destroy(); check(Handler.nextDelayed())
        val barrier = java.util.concurrent.CountDownLatch(1)
        DexInstallScheduler.schedule("chat-time-cancellation-barrier") { barrier.countDown(); true }
        check(barrier.await(5, java.util.concurrent.TimeUnit.SECONDS))
        check(e.bridge.queries == 8 && Handler.delayedCount() == 0 && HookRegistry.get().size() == 0)
    }
    println("wx308 chat-time: $checks production regression groups PASS")
}
