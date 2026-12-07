package dev.yoo.dexkit

import dev.yoo.compat.StatusTextContract
import dev.yoo.hooks.core.DexInstallScheduler
import dev.yoo.hooks.core.FeatureContext
import dev.yoo.utils.HLog
import dev.yoo.utils.KavaReflector
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher
import org.luckypray.dexkit.wrap.DexField
import org.luckypray.dexkit.wrap.DexMethod
import java.lang.reflect.Field
import java.lang.reflect.Method

object StatusTextLocator {
    data class Binding(val key: String, val method: Method, val owner: Field, val limit: Field,
                       val editor: Field, val customEditor: Field) {
        fun valid() = StatusTextContract.layout(method, owner, limit, editor, customEditor)
        fun descriptor() = listOf(DexMethod(method).serialize(), DexField(owner).serialize(),
            DexField(limit).serialize(), DexField(editor).serialize(), DexField(customEditor).serialize()).joinToString("\n")
    }

    fun key(context: FeatureContext): String = DexMethodCache.runtimeKey(
        context.hostContext(), context.hostClassLoader(), StatusTextContract.SCHEMA
    )

    fun resolve(context: FeatureContext, expectedKey: String): Binding? {
        if (!DexInstallScheduler.isInDexKitTask() || expectedKey.isBlank() || key(context) != expectedKey) return null
        try {
            val loader = context.hostClassLoader()
            val prefs = DexMethodCache.prefs(context.hostContext(), "Yoo_status_text_locator_v1")
            if (prefs.getString("runtime", null) != expectedKey) prefs.edit().clear().putString("runtime", expectedKey).apply()
            val cached = prefs.getString("binding", null)
            if (cached != null) {
                try {
                    val parts = cached.split('\n')
                    if (parts.size == 5) {
                        val method = DexMethod(parts[0]).getMethodInstance(loader)
                        val fields = parts.drop(1).map { DexField(it).getFieldInstance(loader) }
                        val restored = Binding(expectedKey, method, fields[0], fields[1], fields[2], fields[3])
                        if (restored.valid() && restored.descriptor() == cached &&
                            KavaReflector.loadClass(method.declaringClass.name, loader) === method.declaringClass) return restored
                    }
                } catch (failure: Throwable) { DexInstallScheduler.rethrowIfCancelled(failure) }
                prefs.edit().remove("binding").apply()
            }
            val matches = context.dexKitBridge().findMethod(FindMethod().matcher(MethodMatcher().usingEqStrings(
                "afterTextChanged inputCount:", "MicroMsg.TextStatus.TextStatusDoWhatActivityV2"
            ))).mapNotNull { data ->
                if (data.isConstructor) return@mapNotNull null
                val method = try { data.getMethodInstance(loader) } catch (failure: Throwable) {
                    DexInstallScheduler.rethrowIfCancelled(failure); return@mapNotNull null
                }
                if (!StatusTextContract.watcher(method)) return@mapNotNull null
                val owner = KavaReflector.declaredFields(method.declaringClass).filter {
                    !KavaReflector.isStatic(it) && it.type.name == StatusTextContract.ACTIVITY
                }.singleOrNull() ?: return@mapNotNull null
                val reads = data.usingFields.filter { it.usingType.isRead() }.mapNotNull { used ->
                    try { used.field.getFieldInstance(loader) } catch (failure: Throwable) {
                        DexInstallScheduler.rethrowIfCancelled(failure); null
                    }
                }.distinct()
                if (owner !in reads) return@mapNotNull null
                val scoped = reads.filter { it.declaringClass === owner.type }
                val limit = scoped.filter { it.type == Integer.TYPE }.singleOrNull() ?: return@mapNotNull null
                val editor = scoped.filter { it.type.name == "com.tencent.mm.ui.widget.MMEditText" }.singleOrNull() ?: return@mapNotNull null
                val custom = scoped.filter { it.type.name == "android.widget.EditText" }.singleOrNull() ?: return@mapNotNull null
                // Preserve the native watcher, weighted counter and truncator. Only its own limit varies.
                val counter = data.invokes.filter { it.returnTypeName == "int" && it.paramCount == 1 }
                val truncator = data.invokes.filter { it.returnTypeName == "java.lang.String" &&
                    it.paramCount == 2 && it.paramTypeNames[0] == "int" }
                if (counter.none { count -> truncator.any { trim -> trim.className == count.className &&
                        trim.paramTypeNames[1] == count.paramTypeNames[0] } }) return@mapNotNull null
                Binding(expectedKey, method, owner, limit, editor, custom).takeIf { it.valid() }
            }.distinctBy { it.method }
            val found = matches.singleOrNull() ?: return null
            if (key(context) != expectedKey) return null
            prefs.edit().putString("binding", found.descriptor()).apply()
            return found
        } catch (failure: Throwable) {
            DexInstallScheduler.rethrowIfCancelled(failure)
            HLog.e("[Yoo:StatusText] 状态词目标定位失败 runtime=$expectedKey", failure)
            return null
        }
    }
}
