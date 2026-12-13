package dev.yoo.hooks.items.script

import android.content.Context
import dev.yoo.dexkit.DexBridgeHolder
import dev.yoo.dexkit.DexMethodCache
import dev.yoo.hooks.core.DexInstallScheduler
import dev.yoo.utils.KavaReflector
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.FindClass
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.ClassMatcher
import org.luckypray.dexkit.query.matchers.MethodMatcher
import java.lang.reflect.Array
import java.lang.reflect.Member
import java.util.ArrayList

class ScriptDexKitBridge @JvmOverloads internal constructor(
    private val dexKitBridge: DexKitBridge?,
    private val dexBridgeHolder: DexBridgeHolder?,
    private val classLoader: ClassLoader,
    context: Context? = null,
    runtimeIdentity: () -> String? = { context?.let { DexMethodCache.runtimeKey(it, classLoader) } }
) {
    private val queryCache = ScriptDexKitQueryCache(runtimeIdentity)

    fun bridge(): DexKitBridge? = dexKitBridge

    fun holder(): DexBridgeHolder? = dexBridgeHolder

    fun findClassList(usingStrings: List<String>?): List<Class<*>> {
        val strings = usingStrings?.filter { it.isNotBlank() }.orEmpty()
        if (strings.isEmpty()) return ArrayList()
        return runCatching {
            val bridge = dexKitBridge ?: return ArrayList()
            val out = linkedSetOf<Class<*>>()
            DexInstallScheduler.runDexKitTask {
                queryCache.withStableIdentity {
                    collectClassMatches(bridge, strings, out)
                    if (out.isEmpty() && strings.size > 1) {
                        strings.forEach {
                            val single = listOf(it)
                            collectClassMatches(bridge, single, out)
                        }
                    }
                }
            }
            ArrayList(out)
        }.onFailure {
            dev.yoo.utils.HLog.e("[Yoo:Script] DexKit查找类失败: ${it.message}", it)
        }.getOrElse { ArrayList() }
    }

    fun findClassList(vararg usingStrings: String): List<Class<*>> {
        return findClassList(usingStrings.toList())
    }

    fun findClassList(usingStrings: Any?): List<Class<*>> {
        return findClassList(normalizeStrings(usingStrings))
    }

    fun findMemberList(usingStrings: List<String>?): List<Member> {
        val strings = usingStrings?.filter { it.isNotBlank() }.orEmpty()
        if (strings.isEmpty()) return ArrayList()
        return runCatching {
            val bridge = dexKitBridge ?: return ArrayList()
            val out = linkedSetOf<Member>()
            DexInstallScheduler.runDexKitTask {
                queryCache.withStableIdentity {
                    out.addAll(methodMatches(bridge, strings))
                    if (out.isEmpty() && strings.size > 1) {
                        strings.forEach {
                            out.addAll(methodMatches(bridge, listOf(it)))
                        }
                    }
                }
            }
            ArrayList(out)
        }.onFailure {
            dev.yoo.utils.HLog.e("[Yoo:Script] DexKit查找成员失败: ${it.message}", it)
        }.getOrElse { ArrayList() }
    }

    fun findMemberList(vararg usingStrings: String): List<Member> {
        return findMemberList(usingStrings.toList())
    }

    fun findMemberList(usingStrings: Any?): List<Member> {
        return findMemberList(normalizeStrings(usingStrings))
    }

    private fun normalizeStrings(value: Any?): List<String> {
        if (value == null) return emptyList()
        if (value is String) return listOf(value)
        if (value is Iterable<*>) return flattenStrings(value)
        if (value.javaClass.isArray) {
            return flattenArray(value)
        }
        return listOf(value.toString())
    }

    private fun flattenStrings(values: Iterable<*>): List<String> {
        val out = ArrayList<String>()
        values.forEach { appendStringValue(it, out) }
        return out
    }

    private fun flattenArray(value: Any): List<String> {
        val out = ArrayList<String>()
        val size = Array.getLength(value)
        for (i in 0 until size) {
            appendStringValue(Array.get(value, i), out)
        }
        return out
    }

    private fun appendStringValue(value: Any?, out: MutableList<String>) {
        when {
            value == null -> Unit
            value is String -> out.add(value)
            value is Iterable<*> -> value.forEach { appendStringValue(it, out) }
            value.javaClass.isArray -> {
                val size = Array.getLength(value)
                for (i in 0 until size) appendStringValue(Array.get(value, i), out)
            }
            else -> out.add(value.toString())
        }
    }

    private fun collectClassMatches(
        bridge: DexKitBridge,
        strings: List<String>,
        out: MutableSet<Class<*>>
    ) {
        appendClassMatches(bridge, strings, out)
        methodMatches(bridge, strings).forEach { out.add(it.declaringClass) }
    }

    private fun methodMatches(
        bridge: DexKitBridge,
        strings: List<String>
    ): List<Member> = queryCache.getOrQuery(ScriptDexKitQueryCache.Kind.MEMBER, strings) {
        val matcher = MethodMatcher().apply { usingStrings(strings) }
        val query = FindMethod().apply { matcher(matcher) }
        var complete = true
        val matches = bridge.findMethod(query).mapNotNull { data ->
            runCatching<Member?> {
                when {
                    data.isConstructor -> data.getConstructorInstance(classLoader)
                    data.isMethod -> data.getMethodInstance(classLoader)
                    else -> null // A static initializer has no reflection Member.
                }
            }.onFailure {
                complete = false
                dev.yoo.utils.HLog.e("[Yoo:Script] DexKit解析成员失败: ${it.message}", it)
            }.getOrNull()
        }.distinct()
        ScriptDexKitQueryCache.Result(matches, complete)
    }

    private fun appendClassMatches(
        bridge: DexKitBridge,
        strings: List<String>,
        out: MutableSet<Class<*>>
    ) {
        out.addAll(queryCache.getOrQuery(ScriptDexKitQueryCache.Kind.CLASS, strings) {
            val matcher = ClassMatcher().apply { usingStrings(strings) }
            val query = FindClass().apply { matcher(matcher) }
            var complete = true
            val matches = bridge.findClass(query).mapNotNull { data ->
                KavaReflector.loadClass(data.name, classLoader).also {
                    if (it == null) complete = false
                }
            }
            ScriptDexKitQueryCache.Result(matches, complete)
        })
    }
}
