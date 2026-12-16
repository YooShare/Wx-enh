package dev.yoo.preferences

import android.content.Context

object TestStorage {
    val booleans = mutableMapOf<String, Boolean>()
    val strings = mutableMapOf<String, String>()
    val integers = mutableMapOf<String, Int>()

    fun reset(interceptOwn: Boolean = false, allowedTalkers: Set<String> = emptySet()) {
        booleans.clear()
        strings.clear()
        integers.clear()
        booleans["qq_music_order_enable"] = true
        booleans["qq_music_order_intercept_own_command"] = interceptOwn
        booleans["qq_music_order_send_as_card"] = true
        booleans["qq_music_order_send_as_voice"] = false
        // Existing runtime cases exercise direct search/send. Separate tests cover list mode.
        booleans["qq_music_order_list_selection_mode"] = false
        strings["qq_music_order_triggers"] = "点歌"
        strings["qq_music_order_allowed_talkers"] = allowedTalkers.joinToString(",", "[", "]") { "\"$it\"" }
    }
}

class TestPreferences {
    fun getBoolean(key: String, defaultValue: Boolean): Boolean = TestStorage.booleans[key] ?: defaultValue
    fun getString(key: String, defaultValue: String): String = TestStorage.strings[key] ?: defaultValue
    fun getInt(key: String, defaultValue: Int): Int = TestStorage.integers[key] ?: defaultValue
    fun edit(): Editor = Editor()

    inner class Editor {
        private val pending = mutableMapOf<String, String>()
        private val pendingInts = mutableMapOf<String, Int>()
        fun putString(key: String, value: String): Editor { pending[key] = value; return this }
        fun putInt(key: String, value: Int): Editor { pendingInts[key] = value; return this }
        fun commit(): Boolean {
            TestStorage.strings.putAll(pending)
            TestStorage.integers.putAll(pendingInts)
            return true
        }
    }
}

object YooStorage {
    fun preferences(context: Context, name: String): TestPreferences = TestPreferences()
}
