package dev.yoo.hooks.items.yooextra

import android.content.Context
import dev.yoo.preferences.YooStorage

object YooExtraSettings {
    const val PREFS_NAME = "Yoo_extra_config"
    private const val LEGACY_PREFS_NAME = "Yoo_wekit_port_config"

    const val KEY_MESSAGE_DETAILS = "message_details_enable"
    const val KEY_MESSAGE_DETAILS_CLICK = "message_details_click_show"
    const val KEY_MESSAGE_DETAILS_LIGHT_BG = "message_details_light_bg"
    const val KEY_MESSAGE_DETAILS_LIGHT_TEXT = "message_details_light_text"
    const val KEY_MESSAGE_DETAILS_DARK_BG = "message_details_dark_bg"
    const val KEY_MESSAGE_DETAILS_DARK_TEXT = "message_details_dark_text"
    const val KEY_MESSAGE_DETAILS_FORMAT = "message_details_format"
    const val KEY_MESSAGE_DETAILS_TIME_FORMAT = "message_details_time_format"
    const val KEY_MESSAGE_DETAILS_MARGIN_LEFT = "message_details_margin_left"
    const val KEY_MESSAGE_DETAILS_MARGIN_TOP = "message_details_margin_top"
    const val KEY_MESSAGE_DETAILS_MARGIN_RIGHT = "message_details_margin_right"
    const val KEY_MESSAGE_DETAILS_MARGIN_BOTTOM = "message_details_margin_bottom"
    const val KEY_MESSAGE_DETAILS_TEXT_SIZE = "message_details_text_size"
    const val KEY_MESSAGE_DETAILS_FORMAT_CONTENT = "message_details_format_content"

    const val DEFAULT_MESSAGE_DETAILS = false
    const val DEFAULT_MESSAGE_DETAILS_CLICK = true
    const val DEFAULT_MESSAGE_DETAILS_LIGHT_BG = "#00000000"
    const val DEFAULT_MESSAGE_DETAILS_LIGHT_TEXT = "#FFFF0000"
    const val DEFAULT_MESSAGE_DETAILS_DARK_BG = "#00000000"
    const val DEFAULT_MESSAGE_DETAILS_DARK_TEXT = "#FFFF0000"
    const val DEFAULT_MESSAGE_DETAILS_FORMAT = "\${time}"
    const val LEGACY_MESSAGE_DETAILS_FORMAT = "\${time} | \${type}"
    const val DEFAULT_MESSAGE_DETAILS_TIME_FORMAT = "HH:mm:ss"
    const val DEFAULT_MESSAGE_DETAILS_MARGIN_HORIZONTAL = 8
    const val DEFAULT_MESSAGE_DETAILS_MARGIN_VERTICAL = 0
    const val MESSAGE_DETAILS_MARGIN_MIN = -6
    const val MESSAGE_DETAILS_MARGIN_MAX = 12
    const val DEFAULT_MESSAGE_DETAILS_TEXT_SIZE = 10
    const val MESSAGE_DETAILS_TEXT_SIZE_MIN = 8
    const val MESSAGE_DETAILS_TEXT_SIZE_MAX = 16
    const val DEFAULT_MESSAGE_DETAILS_FORMAT_CONTENT = false

    /** 独立消息功能只迁移自身配置，保留旧聚合扩展的键及其开关。 */
    @JvmStatic
    @Synchronized
    fun migrateMessageDetailsPreferences(context: Context) {
        val legacy = YooStorage.preferences(context, LEGACY_PREFS_NAME)
        val current = YooStorage.preferences(context, PREFS_NAME)
        val editor = current.edit()
        legacy.all.filterKeys { it.startsWith("message_details_") }.forEach { (key, value) ->
            if (!current.contains(key)) {
                when (value) {
                    is Boolean -> editor.putBoolean(key, value)
                    is Int -> editor.putInt(key, value)
                    is String -> editor.putString(key, value)
                }
            }
        }
        editor.apply()
    }
}
