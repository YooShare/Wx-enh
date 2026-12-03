package dev.yoo.hooks.items.moments

import android.content.SharedPreferences

object SnsAntiRecallSettings {
    const val PREFS_NAME = "Yoo_sns_anti_recall_config"
    const val KEY_HOME_ENABLE = "sns_anti_recall_home_enable"
    const val DEFAULT_HOME_ENABLE = false
    const val KEY_ENABLE = "sns_anti_recall_enable"
    const val KEY_COMMENT_ENABLE = "sns_comment_anti_recall_enable"
    const val KEY_CUSTOM_MARK_ENABLE = "sns_custom_mark_enable"
    const val KEY_CUSTOM_MARK_TEXT = "sns_custom_mark_text"
    const val KEY_COMMENT_CUSTOM_MARK_ENABLE = "sns_comment_custom_mark_enable"
    const val KEY_COMMENT_CUSTOM_MARK_TEXT = "sns_comment_custom_mark_text"
    const val KEY_FORCE_LEGACY_PROFILE = "sns_force_legacy_profile_enable"
    const val DEFAULT_ENABLE = false
    const val DEFAULT_COMMENT_ENABLE = false
    const val DEFAULT_CUSTOM_MARK_ENABLE = false
    const val DEFAULT_CUSTOM_MARK_TEXT = "[已删除]"
    const val DEFAULT_COMMENT_CUSTOM_MARK_ENABLE = false
    const val DEFAULT_COMMENT_CUSTOM_MARK_TEXT = "[已删除]"
    const val DEFAULT_FORCE_LEGACY_PROFILE = false

    /** Missing master state follows legacy recall switches, preserving existing installations. */
    fun homeEnabled(preferences: SharedPreferences): Boolean = if (preferences.contains(KEY_HOME_ENABLE)) {
        preferences.getBoolean(KEY_HOME_ENABLE, DEFAULT_HOME_ENABLE)
    } else {
        preferences.getBoolean(KEY_ENABLE, DEFAULT_ENABLE) ||
            preferences.getBoolean(KEY_COMMENT_ENABLE, DEFAULT_COMMENT_ENABLE)
    }
}
