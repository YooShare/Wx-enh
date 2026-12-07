package dev.yoo.dexkit

import dev.yoo.hooks.core.FeatureContext
import fixture.Host
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.result.MethodData
import org.luckypray.dexkit.result.FieldUse
import java.util.concurrent.CancellationException

private var count = 0
private fun checkCase(name: String, run: () -> Unit) { run(); count++; println("PASS: $name") }

fun main() {
    val holder = Host.Holder::class.java
    val wrapper = Host.Wrapper::class.java
    val signature = arrayOf(holder, wrapper, Integer.TYPE, Integer.TYPE, java.lang.Boolean.TYPE, List::class.java)
    val one = Host.ItemOne::class.java.getDeclaredMethod("bind", *signature)
    val two = Host.ItemTwo::class.java.getDeclaredMethod("bind", *signature)
    val invalid = Host.Invalid::class.java.getDeclaredMethod("bind", String::class.java)
    val bridge = DexKitBridge()
    fun entry(method: java.lang.reflect.Method, hasTime: Boolean = true): MethodData =
        MethodData(method, "MicroMsg.MvvmChattingItem", "[onBindView] finish position:").also {
            if (hasTime) it.usingFields.add(FieldUse("timeTV", "android.widget.TextView"))
        }
    bridge.entries.addAll(listOf(entry(one), entry(two), entry(invalid)))
    val full = Host.Adapter::class.java.getDeclaredMethod("full", holder, Integer.TYPE)
    val payload = Host.Adapter::class.java.getDeclaredMethod("payload", holder, Integer.TYPE, List::class.java)
    val item = Host.Adapter::class.java.getDeclaredMethod("item", Integer.TYPE)
    val adapter = WxEnhFeatureLocator.SwipeBinding(full, payload, item, item)
    val context = FeatureContext(bridge, adapter)
    checkCase("all parallel valid item paths plus full/payload and recycle are returned") {
        DexMethodCache.reset()
        val found = MessageDetailsLocator.locate(context) ?: error("unresolved")
        check(found.items.toSet() == setOf(one, two))
        check(found.methods.containsAll(listOf(one, two, full, payload)))
        check(found.recycled.size == 1 && found.recycled.single().name == "onViewRecycled")
        check(bridge.queries == 1)
    }
    checkCase("validated warm cache avoids DexKit and isolates runtime and loader changes") {
        val queries = bridge.queries
        check(MessageDetailsLocator.locate(context)?.items?.size == 2)
        check(bridge.queries == queries)
        DexMethodCache.runtime = "host-updated"
        check(MessageDetailsLocator.locate(context)?.items?.size == 2)
        check(bridge.queries == queries + 1)
        context.loader = object : ClassLoader(context.loader) {}
        check(MessageDetailsLocator.locate(context)?.items?.size == 2)
        check(bridge.queries == queries + 2)
    }
    checkCase("one corrupt cached method invalidates the entire item result") {
        DexMethodCache.poison(invalid)
        val before = bridge.queries
        check(MessageDetailsLocator.locate(context)?.items?.toSet() == setOf(one, two))
        check(bridge.queries == before + 1)
    }
    checkCase("string-only decoys without actual timeTV field evidence do not install") {
        DexMethodCache.reset(); bridge.entries.clear(); bridge.entries.add(entry(one, false))
        check(MessageDetailsLocator.locate(context) == null)
        bridge.entries.add(entry(one))
        check(MessageDetailsLocator.locate(context)?.items == listOf(one))
    }
    checkCase("direct and reflection-wrapped cancellation are propagated") {
        DexMethodCache.reset(); bridge.failure = CancellationException("cancel")
        check(runCatching { MessageDetailsLocator.locate(context) }.exceptionOrNull() is CancellationException)
        bridge.failure = null; DexMethodCache.reset(); bridge.entries.clear()
        bridge.entries.add(entry(one).also { it.cancelReflection = true })
        check(runCatching { MessageDetailsLocator.locate(context) }.exceptionOrNull() is CancellationException)
    }
    println("Message details actual locator synthetic metadata cases: $count")
}
