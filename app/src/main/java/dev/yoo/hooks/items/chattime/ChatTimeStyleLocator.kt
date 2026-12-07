package dev.yoo.hooks.items.chattime

import android.view.View
import android.widget.TextView
import dev.yoo.dexkit.DexMethodCache
import dev.yoo.hooks.core.DexInstallScheduler
import dev.yoo.hooks.core.FeatureContext
import dev.yoo.utils.KavaReflector
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher
import java.lang.reflect.Method

/** Native chat-row binders only. Full and payload binds dispatch to this same converter. */
internal class ChatTimeStyleLocator(private val context: FeatureContext) {
    private val prefs = DexMethodCache.prefs(context.hostContext(), "Yoo_chat_time_style_method_cache")

    fun resolve(): List<Method> {
        val key = runtimeKey()
        val cached = DexMethodCache.loadList(prefs, key, context.hostClassLoader(), SLOT)
        if (cached.isNotEmpty() && cached.all(::isBindCandidate)) return cached
        if (!DexInstallScheduler.isInDexKitTask()) return emptyList()
        val found = linkedSetOf<Method>()
        // Do not choose the first match: parallel chat converters must form one cache result.
        for (data in context.dexKitBridge().findMethod(
            FindMethod().matcher(MethodMatcher().usingEqStrings(NATIVE_TAG))
        )) {
            if (data.isConstructor || data.usingStrings.none { it.startsWith("[onBindView]") }) continue
            if (data.usingFields.none {
                    it.field.name == "timeTV" && it.field.typeName == TextView::class.java.name &&
                        it.field.declaredClassName.startsWith("com.tencent.mm.ui.chatting.")
                }) continue
            val method = data.getMethodInstance(context.hostClassLoader())
            if (isBindCandidate(method)) found += method
        }
        // Never publish an old scan under a new host/patch/loader identity.
        if (runtimeKey() != key) return emptyList()
        if (found.isEmpty()) {
            DexMethodCache.clear(prefs, runtimeKey(), SLOT)
        } else {
            DexMethodCache.saveList(prefs, runtimeKey(), SLOT, found.toList())
        }
        return found.toList()
    }

    private fun runtimeKey(): String = DexMethodCache.runtimeKey(
        context.hostContext(), context.hostClassLoader(), SCHEMA
    )

    companion object {
        private const val NATIVE_TAG = "MicroMsg.MvvmChattingItem"
        private const val SCHEMA = "chat_time_style_v3_native_rows"
        private const val SLOT = "chat_time_binders"

        internal fun isBindCandidate(method: Method): Boolean {
            val types = method.parameterTypes
            return !KavaReflector.isStatic(method) && !KavaReflector.isAbstract(method) &&
                method.returnType == Void.TYPE && types.size == 6 &&
                rootField(types[0]) != null && !types[1].isPrimitive &&
                types[2] == Integer.TYPE && types[3] == Integer.TYPE &&
                types[4] == java.lang.Boolean.TYPE && java.util.List::class.java.isAssignableFrom(types[5]) &&
                ChatTimeStyleAccess.fields(method.declaringClass).count { isChatAdapter(it.type) } == 1
        }

        internal fun rootField(type: Class<*>): java.lang.reflect.Field? =
            ChatTimeStyleAccess.fields(type).firstOrNull {
                (it.name == "itemView" || it.name == "convertView") && View::class.java.isAssignableFrom(it.type)
            }

        internal fun isChatAdapter(type: Class<*>): Boolean {
            var current: Class<*>? = type
            while (current != null && current != Any::class.java) {
                if (current.name == "com.tencent.mm.view.recyclerview.WxRecyclerAdapter") return true
                current = current.superclass
            }
            return false
        }
    }
}
