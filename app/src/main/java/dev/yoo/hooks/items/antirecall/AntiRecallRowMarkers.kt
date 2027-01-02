package dev.yoo.hooks.items.antirecall

import android.content.Context
import dev.yoo.preferences.YooStorage
import java.util.LinkedHashSet

/** Bounded, preference-backed set of `<talker>:<msgSvrId>` keys for row-badge mode. */
internal object AntiRecallRowMarkers {
    private const val MAX_KEYS = 4096
    private val lock = Any()
    @Volatile private var cachedKeys: Set<String>? = null

    fun record(context: Context, talker: String, ids: Iterable<Long>): Set<Long> = synchronized(lock) {
        if (talker.isBlank()) return@synchronized emptySet()
        val validIds = ids.filterTo(linkedSetOf()) { it > 0L }
        if (validIds.isEmpty()) return@synchronized emptySet()
        val keys = LinkedHashSet(load(context))
        validIds.forEach { keys += encode(talker, it) }
        val bounded = keys.toList().takeLast(MAX_KEYS).toSet()
        YooStorage.preferences(context, AntiRecallSettings.PREFS_NAME).edit()
            .putStringSet(AntiRecallSettings.KEY_RECALLED_KEYS, bounded)
            .apply()
        cachedKeys = bounded
        validIds
    }

    fun contains(context: Context, talker: String, id: Long): Boolean {
        if (talker.isBlank() || id <= 0L) return false
        return encode(talker, id) in load(context)
    }

    fun clear(context: Context) = synchronized(lock) {
        YooStorage.preferences(context, AntiRecallSettings.PREFS_NAME).edit()
            .putStringSet(AntiRecallSettings.KEY_RECALLED_KEYS, emptySet())
            .apply()
        cachedKeys = emptySet()
    }

    fun invalidate() = synchronized(lock) {
        cachedKeys = null
    }

    private fun load(context: Context): Set<String> = cachedKeys ?: synchronized(lock) {
        cachedKeys ?: run {
            val stored = try {
                YooStorage.preferences(context, AntiRecallSettings.PREFS_NAME)
                    .getStringSet(AntiRecallSettings.KEY_RECALLED_KEYS, emptySet())
                    .orEmpty()
            } catch (_: ClassCastException) {
                emptySet()
            }
            stored.toSet().also { cachedKeys = it }
        }
    }

    private fun encode(talker: String, id: Long): String = "$talker:$id"
}
