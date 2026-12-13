package dev.yoo.hooks.items.script

import java.util.ArrayList
import java.util.LinkedHashMap

/** One bridge owns this cache, including its resolved members and ClassLoader lifetime. */
internal class ScriptDexKitQueryCache(
    private val runtimeIdentity: () -> String?,
    private val maxEntries: Int = 64
) {
    internal enum class Kind { CLASS, MEMBER }

    internal data class Result<T>(val values: List<T>, val cacheable: Boolean = true)

    // A list key preserves order and cannot collide on separators inside an anchor.
    private data class Key(val kind: Kind, val strings: List<String>)

    private val entries = LinkedHashMap<Key, List<*>>(16, 0.75f, true)
    private var currentIdentity: String? = null

    init {
        require(maxEntries > 0)
    }

    /** Call within the shared DexKit lane, before taking this instance's monitor. */
    @Synchronized
    internal fun <T> getOrQuery(kind: Kind, strings: List<String>, query: () -> Result<T>): List<T> {
        val identity = readIdentity()
        updateIdentity(identity)
        // Legacy callers without a Context cannot provide a complete runtime identity.
        if (identity == null) return ArrayList(query().values)
        val key = Key(kind, ArrayList(strings))
        entries[key]?.let {
            // Each kind is used with one result type by ScriptDexKitBridge.
            @Suppress("UNCHECKED_CAST")
            return ArrayList(it as List<T>)
        }

        val result = query()
        val afterQuery = readIdentity()
        updateIdentity(afterQuery)
        // A caller may immediately install a hook from these members. Do not deliver old
        // descriptors after an upgrade/patch, even when they would not enter the new cache.
        check(identity == afterQuery) { "微信运行身份在脚本定位期间变化，请稍后重试" }
        if (result.cacheable) {
            entries[key] = ArrayList(result.values)
            while (entries.size > maxEntries) {
                val oldest = entries.entries.iterator()
                oldest.next()
                oldest.remove()
            }
        }
        return ArrayList(result.values)
    }

    private fun readIdentity(): String? = runtimeIdentity()?.takeIf { it.isNotBlank() }

    /** A class query combines class and member subqueries; reject mixed-runtime results. */
    @Synchronized
    internal fun <T> withStableIdentity(query: () -> T): T {
        val identity = readIdentity()
        updateIdentity(identity)
        val result = query()
        val afterQuery = readIdentity()
        updateIdentity(afterQuery)
        check(identity == afterQuery) { "微信运行身份在脚本定位期间变化，请稍后重试" }
        return result
    }

    private fun updateIdentity(identity: String?) {
        if (identity == currentIdentity) return
        entries.clear()
        currentIdentity = identity
    }
}
