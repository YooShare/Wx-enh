package dev.yoo.hooks.items.chattime

import android.content.SharedPreferences
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ChatTimeStyleSettings {
    const val LEGACY_FEATURE_ID = "chat_time_style"
    const val PREFS_NAME = "Yoo_chat_time_style_config"

    const val KEY_ENABLE = "chat_time_enable"
    const val KEY_MODE = "chat_time_mode"
    const val KEY_TIME_FORMAT = "chat_time_format"
    const val KEY_MERGED_GLOBAL_MIGRATED = "chat_time_merged_global_migrated"

    const val MODE_ORIGINAL = "original"
    const val MODE_EVERY = "every"
    const val MODE_CUSTOM = "custom"
    const val MODE_HIDDEN = "hidden"

    const val DEFAULT_ENABLE = true
    const val DEFAULT_MODE = MODE_ORIGINAL
    const val DEFAULT_TIME_FORMAT = "yyyy-MM-dd HH:mm:ss"

    /** The merged feature's old global-off state takes precedence over its local style switch. */
    internal fun migrateLegacyGlobalEnable(prefs: SharedPreferences, legacyEnabled: Boolean) {
        if (prefs.getBoolean(KEY_MERGED_GLOBAL_MIGRATED, false)) return
        val editor = prefs.edit()
        if (!legacyEnabled) editor.putBoolean(KEY_ENABLE, false)
        editor.putBoolean(KEY_MERGED_GLOBAL_MIGRATED, true).apply()
    }

    /** 微信原生时间间隔：相邻显示的时间标签至少相隔 5 分钟 */
    const val NATIVE_INTERVAL_MS = 5 * 60 * 1000L

    /** Invalid, blank or unbounded imported/user patterns keep a usable native-chat label. */
    internal fun formatTime(timestamp: Long, pattern: String?, locale: Locale = Locale.getDefault()): String {
        val safePattern = pattern?.takeIf { it.isNotBlank() && it.length <= 512 } ?: DEFAULT_TIME_FORMAT
        return try {
            SimpleDateFormat(safePattern, locale).format(Date(timestamp))
        } catch (_: IllegalArgumentException) {
            SimpleDateFormat(DEFAULT_TIME_FORMAT, locale).format(Date(timestamp))
        }
    }

    fun normalizeMode(value: String?): String = when (value) {
        MODE_EVERY -> MODE_EVERY
        MODE_CUSTOM -> MODE_CUSTOM
        MODE_HIDDEN -> MODE_HIDDEN
        else -> MODE_ORIGINAL
    }
}
