package dev.yoo.crash

import android.content.Context
import dev.yoo.preferences.YooStorage

object CrashReportSettings {
    const val PREFS_NAME = "Yoo_crash_report_config"
    const val KEY_ENABLE = "crash_report_enable"
    const val DEFAULT_ENABLE = false

    @JvmStatic
    fun isEnabled(context: Context): Boolean {
        return YooStorage.preferences(context, PREFS_NAME)
            .getBoolean(KEY_ENABLE, DEFAULT_ENABLE)
    }
}
