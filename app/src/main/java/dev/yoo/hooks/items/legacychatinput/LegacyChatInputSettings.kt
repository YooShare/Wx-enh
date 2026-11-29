package dev.yoo.hooks.items.legacychatinput

import android.content.Context
import android.content.SharedPreferences
import dev.yoo.preferences.YooStorage

object LegacyChatInputSettings {
    const val PREFS_NAME = "Yoo_legacy_chat_input_config"
    const val KEY_ENABLE = "legacy_chat_input_enable"
    const val DEFAULT_ENABLE = false

    fun preferences(context: Context): SharedPreferences =
        YooStorage.preferences(context, PREFS_NAME)
}
