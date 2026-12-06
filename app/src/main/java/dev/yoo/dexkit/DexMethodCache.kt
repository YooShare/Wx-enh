package dev.yoo.dexkit

import android.content.Context
import android.content.SharedPreferences
import dev.yoo.hooks.api.runtime.WeChatVersionApi
import dev.yoo.preferences.YooStorage
import org.luckypray.dexkit.wrap.DexMethod
import java.lang.reflect.Constructor
import java.lang.reflect.Method

object DexMethodCache {
    private const val CACHE_KEY = "cache.key"
    private const val SCHEMA_KEY = "cache.schema"

    /**
     * Locator contracts have an independent identity: the runtime key deliberately ignores
     * process/loader suffixes, so appending a schema to that suffix cannot invalidate it.
     * Call this before loading or saving a feature's descriptors, not user preferences.
     */
    @JvmStatic
    fun ensureSchema(prefs: SharedPreferences, schema: String?): Boolean {
        if (schema.isNullOrBlank()) return false
        // @JvmStatic would otherwise synchronize on the class, unlike the instance
        // load/save methods. Use their same object monitor for the complete transaction.
        return synchronized(this) {
            runCatching {
                if (prefs.getString(SCHEMA_KEY, "") == schema) return@runCatching true
                prefs.edit().clear().putString(SCHEMA_KEY, schema).commit() &&
                    prefs.getString(SCHEMA_KEY, "") == schema
            }.getOrDefault(false)
        }
    }

    fun prefs(context: Context, name: String): SharedPreferences {
        return YooStorage.preferences(context, name)
    }

    fun runtimeKey(context: Context, classLoader: ClassLoader): String {
        return WeChatVersionApi.buildCacheKey(context, classLoader)
    }

    @Synchronized
    fun load(
        prefs: SharedPreferences,
        runtimeKey: String,
        classLoader: ClassLoader,
        name: String
    ): Method? {
        if (runtimeKey.isBlank()) return null
        if (!ensureRuntimeKey(prefs, runtimeKey)) return null
        val descriptor = prefs.getString(name, "")?.takeIf { it.isNotBlank() } ?: return null
        return runCatching { DexMethod(descriptor).getMethodInstance(classLoader) }.getOrNull()
    }

    /**
     * Reuses a descriptor located in another process of the same WeChat runtime.
     * The final cache-key segment is the process ClassLoader fingerprint; every
     * package, version, APK and Tinker segment before it must still match. The
     * descriptor is resolved again against the current process ClassLoader.
     */
    @Synchronized
    fun loadCrossProcess(
        prefs: SharedPreferences,
        runtimeKey: String,
        classLoader: ClassLoader,
        name: String
    ): Method? {
        if (runtimeKey.isBlank()) return null
        val cachedRuntimeKey = prefs.getString(CACHE_KEY, "").orEmpty()
        if (!sameRuntimeAcrossProcesses(cachedRuntimeKey, runtimeKey)) return null
        val descriptor = prefs.getString(name, "")?.takeIf { it.isNotBlank() } ?: return null
        return runCatching { DexMethod(descriptor).getMethodInstance(classLoader) }.getOrNull()
    }

    @Synchronized
    fun save(
        prefs: SharedPreferences,
        runtimeKey: String,
        name: String,
        method: Method?
    ) {
        if (runtimeKey.isBlank() || method == null) return
        runCatching {
            editorForRuntime(prefs, runtimeKey)
                .putString(name, method.toDexDescriptor())
                .apply()
        }
    }

    @Synchronized
    fun loadConstructor(
        prefs: SharedPreferences,
        runtimeKey: String,
        classLoader: ClassLoader,
        name: String
    ): Constructor<*>? {
        if (runtimeKey.isBlank()) return null
        if (!ensureRuntimeKey(prefs, runtimeKey)) return null
        val descriptor = prefs.getString(name, "")?.takeIf { it.isNotBlank() } ?: return null
        return runCatching { DexMethod(descriptor).getConstructorInstance(classLoader) }.getOrNull()
    }

    @Synchronized
    fun saveConstructor(
        prefs: SharedPreferences,
        runtimeKey: String,
        name: String,
        constructor: Constructor<*>?
    ) {
        if (runtimeKey.isBlank() || constructor == null) return
        runCatching {
            editorForRuntime(prefs, runtimeKey)
                .putString(name, constructor.toDexDescriptor())
                .apply()
        }
    }

    @Synchronized
    fun loadList(
        prefs: SharedPreferences,
        runtimeKey: String,
        classLoader: ClassLoader,
        name: String
    ): List<Method> {
        if (runtimeKey.isBlank()) return emptyList()
        if (!ensureRuntimeKey(prefs, runtimeKey)) return emptyList()
        val descriptors = prefs.getString(name, "")?.takeIf { it.isNotBlank() } ?: return emptyList()
        val methods = descriptors.split('\n').filter { it.isNotBlank() }.map { descriptor ->
            runCatching { DexMethod(descriptor).getMethodInstance(classLoader) }.getOrNull()
        }
        // An incomplete group is a cache miss, not a successfully restored binding set.
        return if (methods.any { it == null }) emptyList() else methods.filterNotNull()
    }

    @Synchronized
    fun loadListCrossProcess(
        prefs: SharedPreferences,
        runtimeKey: String,
        classLoader: ClassLoader,
        name: String
    ): List<Method> {
        if (runtimeKey.isBlank()) return emptyList()
        val cachedRuntimeKey = prefs.getString(CACHE_KEY, "").orEmpty()
        if (!sameRuntimeAcrossProcesses(cachedRuntimeKey, runtimeKey)) return emptyList()
        val descriptors = prefs.getString(name, "")?.takeIf { it.isNotBlank() } ?: return emptyList()
        val methods = descriptors.split('\n').filter { it.isNotBlank() }.map { descriptor ->
            runCatching { DexMethod(descriptor).getMethodInstance(classLoader) }.getOrNull()
        }
        // An incomplete group is a cache miss, not a successfully restored binding set.
        return if (methods.any { it == null }) emptyList() else methods.filterNotNull()
    }

    @Synchronized
    fun saveList(
        prefs: SharedPreferences,
        runtimeKey: String,
        name: String,
        methods: List<Method>
    ) {
        if (runtimeKey.isBlank() || methods.isEmpty()) return
        runCatching {
            editorForRuntime(prefs, runtimeKey)
                .putString(name, methods.distinctBy { it.toGenericString() }.joinToString("\n") { it.toDexDescriptor() })
                .apply()
        }
    }

    @Synchronized
    fun clear(
        prefs: SharedPreferences,
        runtimeKey: String,
        name: String
    ) {
        runCatching {
            if (runtimeKey.isNotBlank()) {
                editorForRuntime(prefs, runtimeKey).remove(name).apply()
            }
        }
    }

    private fun Method.toDexDescriptor(): String {
        return buildString {
            append('L')
            append(declaringClass.name.replace('.', '/'))
            append(";->")
            append(name)
            append('(')
            parameterTypes.forEach { append(it.toDexType()) }
            append(')')
            append(returnType.toDexType())
        }
    }

    private fun Constructor<*>.toDexDescriptor(): String {
        return buildString {
            append('L')
            append(declaringClass.name.replace('.', '/'))
            append(";-><init>(")
            parameterTypes.forEach { append(it.toDexType()) }
            append(")V")
        }
    }

    private fun Class<*>.toDexType(): String {
        if (isPrimitive) {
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
                else -> "V"
            }
        }
        if (isArray) return name.replace('.', '/')
        return "L${name.replace('.', '/')};"
    }

    private fun ensureRuntimeKey(prefs: SharedPreferences, runtimeKey: String): Boolean {
        if (runtimeKey.isBlank()) return false
        val cachedKey = prefs.getString(CACHE_KEY, "").orEmpty()
        if (sameRuntime(cachedKey, runtimeKey)) return true
        val updated = runCatching { editorForRuntime(prefs, runtimeKey).commit() }.getOrDefault(false)
        return updated && prefs.getString(CACHE_KEY, "") == runtimeKey
    }

    private fun editorForRuntime(prefs: SharedPreferences, runtimeKey: String): SharedPreferences.Editor {
        val editor = prefs.edit()
        if (!sameRuntime(prefs.getString(CACHE_KEY, ""), runtimeKey)) {
            val schema = prefs.getString(SCHEMA_KEY, null)
            editor.clear()
            if (schema != null) editor.putString(SCHEMA_KEY, schema)
        }
        return editor.putString(CACHE_KEY, runtimeKey)
    }

    private fun sameRuntimeAcrossProcesses(cachedRuntimeKey: String, runtimeKey: String): Boolean {
        if (cachedRuntimeKey.isBlank() || runtimeKey.isBlank()) return false
        return DexCacheIdentity.sameRuntime(cachedRuntimeKey, runtimeKey)
    }

    private fun sameRuntime(cachedRuntimeKey: String?, runtimeKey: String): Boolean =
        DexCacheIdentity.sameRuntime(cachedRuntimeKey, runtimeKey)
}
