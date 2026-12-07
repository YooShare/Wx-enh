package dev.yoo.dexkit

import android.content.Context
import android.content.SharedPreferences
import dev.yoo.hooks.api.runtime.WeChatVersionApi
import dev.yoo.preferences.YooStorage
import dev.yoo.utils.KavaReflector
import org.luckypray.dexkit.wrap.DexMethod
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.util.concurrent.CancellationException

/** Descriptors are partitioned by the complete current runtime and feature key. No Method is retained globally. */
object DexMethodCache {
    fun prefs(context: Context, name: String): SharedPreferences = YooStorage.preferences(context, name)

    fun runtimeKey(context: Context, classLoader: ClassLoader): String =
        WeChatVersionApi.buildCacheKey(context, classLoader)

    fun runtimeKey(context: Context, classLoader: ClassLoader, featureSchema: String): String =
        WeChatVersionApi.buildCacheKey(context, classLoader, featureSchema)

    fun load(prefs: SharedPreferences, runtimeKey: String, classLoader: ClassLoader, name: String): Method? {
        val descriptor = read(prefs, runtimeKey, name) ?: return null
        return cacheOrMiss { resolveMethod(descriptor, classLoader) }
    }

    /** Same stable loader structure can share descriptors across processes; loader differences cannot. */
    fun loadCrossProcess(prefs: SharedPreferences, runtimeKey: String, classLoader: ClassLoader, name: String): Method? =
        load(prefs, runtimeKey, classLoader, name)

    fun save(prefs: SharedPreferences, runtimeKey: String, name: String, method: Method?) {
        if (method != null) cacheOrMiss { write(prefs, runtimeKey, name, method.toDexDescriptor()) }
    }

    fun loadConstructor(prefs: SharedPreferences, runtimeKey: String, classLoader: ClassLoader, name: String): Constructor<*>? {
        val descriptor = read(prefs, runtimeKey, name) ?: return null
        return cacheOrMiss {
            DexMethod(descriptor).getConstructorInstance(classLoader).takeIf {
                it.toDexDescriptor() == descriptor && isCurrentType(it.declaringClass, classLoader) &&
                    it.parameterTypes.all { type -> isCurrentType(type, classLoader) }
            }
        }
    }

    fun saveConstructor(prefs: SharedPreferences, runtimeKey: String, name: String, constructor: Constructor<*>?) {
        if (constructor != null) cacheOrMiss { write(prefs, runtimeKey, name, constructor.toDexDescriptor()) }
    }

    fun loadList(prefs: SharedPreferences, runtimeKey: String, classLoader: ClassLoader, name: String): List<Method> {
        val descriptors = read(prefs, runtimeKey, name) ?: return emptyList()
        // A list is one locator result. A corrupt/missing member invalidates only this result, never a subset.
        return cacheOrMiss {
            descriptors.split('\n').map { descriptor ->
                if (descriptor.isBlank()) return@cacheOrMiss null
                resolveMethod(descriptor, classLoader) ?: return@cacheOrMiss null
            }
        } ?: emptyList()
    }

    fun loadListCrossProcess(prefs: SharedPreferences, runtimeKey: String, classLoader: ClassLoader, name: String): List<Method> =
        loadList(prefs, runtimeKey, classLoader, name)

    fun saveList(prefs: SharedPreferences, runtimeKey: String, name: String, methods: List<Method>) {
        if (methods.isEmpty()) return
        cacheOrMiss { write(prefs, runtimeKey, name, methods.map { it.toDexDescriptor() }.distinct().joinToString("\n")) }
    }

    fun clear(prefs: SharedPreferences, runtimeKey: String, name: String) {
        if (runtimeKey.isBlank() || name.isBlank()) return
        cacheOrMiss { prefs.edit().remove(DexCacheIdentity.entryKey(runtimeKey, name)).apply() }
    }

    private fun read(prefs: SharedPreferences, runtimeKey: String, name: String): String? {
        if (runtimeKey.isBlank() || name.isBlank()) return null
        return cacheOrMiss { prefs.getString(DexCacheIdentity.entryKey(runtimeKey, name), null)?.takeIf { it.isNotBlank() } }
    }

    private fun write(prefs: SharedPreferences, runtimeKey: String, name: String, descriptor: String) {
        if (runtimeKey.isBlank() || name.isBlank()) return
        cacheOrMiss { prefs.edit().putString(DexCacheIdentity.entryKey(runtimeKey, name), descriptor).apply() }
    }

    private fun resolveMethod(descriptor: String, loader: ClassLoader): Method? {
        val method = DexMethod(descriptor).getMethodInstance(loader)
        // DexKit/reflection may find an inherited method or ignore a return descriptor. Reject either.
        return method.takeIf {
            it.toDexDescriptor() == descriptor && isCurrentType(it.declaringClass, loader) &&
                isCurrentType(it.returnType, loader) && it.parameterTypes.all { type -> isCurrentType(type, loader) }
        }
    }

    private fun isCurrentType(type: Class<*>, loader: ClassLoader): Boolean =
        type.isPrimitive || KavaReflector.loadClass(type.name, loader) === type

    private inline fun <T> cacheOrMiss(block: () -> T): T? = try {
        block()
    } catch (error: Throwable) {
        var cause: Throwable? = error
        val seen = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Throwable, Boolean>())
        while (cause != null && seen.add(cause)) {
            if (cause is CancellationException) throw cause
            if (cause is InterruptedException) {
                Thread.currentThread().interrupt()
                throw CancellationException("定位缓存操作已中断").apply { initCause(error) }
            }
            cause = cause.cause
        }
        null
    }

    private fun Method.toDexDescriptor(): String = buildString {
        append('L').append(declaringClass.name.replace('.', '/')).append(";->").append(name).append('(')
        parameterTypes.forEach { append(it.toDexType()) }
        append(')').append(returnType.toDexType())
    }

    private fun Constructor<*>.toDexDescriptor(): String = buildString {
        append('L').append(declaringClass.name.replace('.', '/')).append(";-><init>(")
        parameterTypes.forEach { append(it.toDexType()) }
        append(")V")
    }

    private fun Class<*>.toDexType(): String {
        if (isArray) return name.replace('.', '/')
        if (!isPrimitive) return "L${name.replace('.', '/')};"
        return when (this) {
            java.lang.Void.TYPE -> "V"
            java.lang.Boolean.TYPE -> "Z"
            java.lang.Byte.TYPE -> "B"
            java.lang.Character.TYPE -> "C"
            java.lang.Short.TYPE -> "S"
            java.lang.Integer.TYPE -> "I"
            java.lang.Long.TYPE -> "J"
            java.lang.Float.TYPE -> "F"
            java.lang.Double.TYPE -> "D"
            else -> error("Unknown primitive type: $this")
        }
    }
}
