package dev.yoo.dexkit

import android.view.View
import dev.yoo.compat.DynamicFeatureContracts
import dev.yoo.hooks.core.DexInstallScheduler
import dev.yoo.hooks.core.FeatureContext
import dev.yoo.utils.HLog
import dev.yoo.utils.KavaReflector
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** Message-only discovery; never called from row, preference, attachment or pre-draw callbacks. */
internal object MessageDetailsLocator {
    private const val SCHEMA = "message-details-paths-v1"

    data class Targets(
        val adapter: WxEnhFeatureLocator.SwipeBinding,
        val items: List<Method>,
        val recycled: List<Method>
    ) {
        val methods: List<Method> get() = (listOf(adapter.full, adapter.payload) + items).distinct()
    }

    fun locate(context: FeatureContext): Targets? {
        var result: Targets? = null
        DexInstallScheduler.runDexKitTask(Runnable {
            try {
                // The shared verified shape includes full, payload, typed getItem and its bridge.
                // Exact 78/80 ABI is preferred there; unknown versions retain string/edge discovery.
                val adapter = WxEnhFeatureLocator.swipeBinding(context) ?: return@Runnable
                val holder = adapter.full.parameterTypes[0]
                val recycled = generateSequence(adapter.full.declaringClass) { it.superclass }
                    .takeWhile { it != Any::class.java }.flatMap { KavaReflector.declaredMethods(it).asSequence() }
                    .filter { method ->
                        DynamicFeatureContracts.instance(method) && method.name == "onViewRecycled" &&
                            method.returnType == Void.TYPE && method.parameterTypes.size == 1 &&
                            method.parameterTypes[0].isAssignableFrom(holder)
                    }.distinct().toList()
                if (recycled.isEmpty()) return@Runnable
                val prefs = DexMethodCache.prefs(context.hostContext(), "Yoo_message_details_$SCHEMA")
                val runtime = DexMethodCache.runtimeKey(context.hostContext(), context.hostClassLoader())
                val key = runtime.takeIf { it.isNotBlank() }?.let { "$it|$SCHEMA" }.orEmpty()
                val cached = DexMethodCache.loadList(prefs, key, context.hostClassLoader(), "items")
                if (cached.isNotEmpty() && cached.all(::itemBind)) {
                    result = Targets(adapter, cached, recycled)
                    return@Runnable
                }
                DexMethodCache.clear(prefs, key, "items")
                val items = context.dexKitBridge().findMethod(FindMethod().matcher(MethodMatcher().apply {
                    usingStrings(listOf("MicroMsg.MvvmChattingItem", "[onBindView]"))
                })).filter { data ->
                    // Prove that this is the business binder that mutates the native time holder.
                    data.usingFields.any { used ->
                        used.field.name == "timeTV" && used.field.typeName == "android.widget.TextView"
                    }
                }.mapNotNull { data ->
                    try { data.getMethodInstance(context.hostClassLoader()).takeIf(::itemBind) }
                    catch (failure: Throwable) { DexInstallScheduler.rethrowIfCancelled(failure); null }
                }.distinct()
                // All independently verified item paths are needed; do not select the first match.
                if (items.isEmpty()) return@Runnable
                DexMethodCache.saveList(prefs, key, "items", items)
                result = Targets(adapter, items, recycled)
            } catch (failure: Throwable) {
                DexInstallScheduler.rethrowIfCancelled(failure)
                HLog.e("[Yoo:MessageDetails] 消息绑定定位失败", failure)
            }
        })
        return result
    }

    private fun itemBind(method: Method): Boolean {
        val p = method.parameterTypes
        if (!DynamicFeatureContracts.instance(method) || method.returnType != Void.TYPE || p.size != 6 ||
            p[2] != Integer.TYPE || p[3] != Integer.TYPE || p[4] != java.lang.Boolean.TYPE ||
            p[5] != List::class.java || !DynamicFeatureContracts.hostReference(p[1])) return false
        return generateSequence(p[0]) { it.superclass }.takeWhile { it != Any::class.java }.any { owner ->
            KavaReflector.declaredFields(owner).any { field ->
                !Modifier.isStatic(field.modifiers) && field.name == "itemView" && field.type == View::class.java
            }
        }
    }
}
