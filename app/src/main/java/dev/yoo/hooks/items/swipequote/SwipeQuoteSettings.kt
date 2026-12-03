package dev.yoo.hooks.items.swipequote

import android.content.SharedPreferences

object SwipeQuoteSettings {
    const val PREFS_NAME = "Yoo_swipe_quote_config"
    const val KEY_HOME_ENABLE = "swipe_home_enable"
    const val DEFAULT_HOME_ENABLE = false
    const val KEY_ENABLE = "swipe_quote_enable"
    const val KEY_REPEAT_ENABLE = "swipe_repeat_enable"
    const val KEY_REPEAT_MENU_ENABLE = "repeat_menu_enable"
    const val DEFAULT_ENABLE = false
    const val DEFAULT_REPEAT_ENABLE = false
    const val DEFAULT_REPEAT_MENU_ENABLE = false

    /** Missing master state follows legacy child toggles, preserving existing installations. */
    fun homeEnabled(preferences: SharedPreferences): Boolean = if (preferences.contains(KEY_HOME_ENABLE)) {
        preferences.getBoolean(KEY_HOME_ENABLE, DEFAULT_HOME_ENABLE)
    } else {
        preferences.getBoolean(KEY_ENABLE, DEFAULT_ENABLE) ||
            preferences.getBoolean(KEY_REPEAT_ENABLE, DEFAULT_REPEAT_ENABLE) ||
            preferences.getBoolean(KEY_REPEAT_MENU_ENABLE, DEFAULT_REPEAT_MENU_ENABLE)
    }
}
