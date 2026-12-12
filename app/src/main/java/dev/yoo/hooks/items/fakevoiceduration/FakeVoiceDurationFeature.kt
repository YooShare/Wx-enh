package dev.yoo.hooks.items.fakevoiceduration

import android.content.Context
import dev.yoo.preferences.YooStorage

/** Configuration compatibility used by the public voice sender. */
class FakeVoiceDurationFeature private constructor() {
    companion object {
        const val ID = "fake_voice_duration"

        @JvmStatic
        fun isEnabled(context: Context?): Boolean {
            if (context == null) return false
            val sp = YooStorage.preferences(context, FakeVoiceDurationSettings.PREFS_NAME)
            return sp.getBoolean(
                FakeVoiceDurationSettings.KEY_ENABLE,
                FakeVoiceDurationSettings.DEFAULT_ENABLE
            )
        }

        @JvmStatic
        fun durationMillis(context: Context?): Int {
            if (context == null) return FakeVoiceDurationSettings.DEFAULT_DURATION_SECONDS * 1000
            val sp = YooStorage.preferences(context, FakeVoiceDurationSettings.PREFS_NAME)
            val seconds = sp.getInt(
                FakeVoiceDurationSettings.KEY_DURATION_SECONDS,
                FakeVoiceDurationSettings.DEFAULT_DURATION_SECONDS
            ).coerceIn(
                FakeVoiceDurationSettings.MIN_DURATION_SECONDS,
                FakeVoiceDurationSettings.MAX_DURATION_SECONDS
            )
            return seconds * 1000
        }
    }
}
