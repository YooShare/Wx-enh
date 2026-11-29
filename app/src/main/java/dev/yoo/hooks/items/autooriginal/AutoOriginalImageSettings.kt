package dev.yoo.hooks.items.autooriginal

import android.content.Context
import dev.yoo.preferences.YooStorage

object AutoOriginalImageSettings {
    const val PREFS_NAME = "Yoo_auto_original_image_config"
    const val KEY_ENABLE = "auto_original_image_enable"
    const val DEFAULT_ENABLE = false

    fun preferences(context: Context) = YooStorage.preferences(context, PREFS_NAME)
}
