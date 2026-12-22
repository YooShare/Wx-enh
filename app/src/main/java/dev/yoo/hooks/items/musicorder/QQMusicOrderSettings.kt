package dev.yoo.hooks.items.musicorder

import android.content.Context
import dev.yoo.feature.music.QQMusicAccountConfig
import dev.yoo.preferences.YooStorage
import org.json.JSONArray

class QQMusicOrderSettings(context: Context?) {
    private val prefs = context?.let { YooStorage.preferences(it, PREFS_NAME) }

    fun isEnabled(): Boolean = boolean(KEY_ENABLE, DEFAULT_ENABLE)

    fun interceptOwnCommand(): Boolean = boolean(KEY_INTERCEPT_OWN_COMMAND, DEFAULT_INTERCEPT_OWN_COMMAND)

    fun sendAsCard(): Boolean = boolean(KEY_SEND_AS_CARD, DEFAULT_SEND_AS_CARD)

    fun useMusicVideoCard(): Boolean = boolean(KEY_USE_MUSIC_VIDEO_CARD, DEFAULT_USE_MUSIC_VIDEO_CARD)

    fun listSelectionMode(): Boolean = boolean(KEY_LIST_SELECTION_MODE, DEFAULT_LIST_SELECTION_MODE)

    fun xmlListMode(): Boolean = boolean(KEY_XML_LIST_MODE, DEFAULT_XML_LIST_MODE)

    fun searchListLength(): Int = int(KEY_SEARCH_LIST_LENGTH, DEFAULT_SEARCH_LIST_LENGTH)
        .coerceIn(MIN_SEARCH_LIST_LENGTH, MAX_SEARCH_LIST_LENGTH)

    fun sendAsVoice(): Boolean = boolean(KEY_SEND_AS_VOICE, DEFAULT_SEND_AS_VOICE)

    fun customSingerEnabled(): Boolean = boolean(KEY_CUSTOM_SINGER, DEFAULT_CUSTOM_SINGER)

    fun replaceSingerWithNickname(): Boolean = boolean(KEY_REPLACE_SINGER_WITH_NICKNAME, DEFAULT_REPLACE_SINGER_WITH_NICKNAME)

    fun replaceCoverWithAvatar(): Boolean = boolean(KEY_REPLACE_COVER_WITH_AVATAR, DEFAULT_REPLACE_COVER_WITH_AVATAR)

    fun defaultSinger(): String = string(KEY_DEFAULT_SINGER, DEFAULT_SINGER).trim()

    fun appId(): String = string(KEY_APP_ID, DEFAULT_APP_ID).trim().ifBlank { DEFAULT_APP_ID }

    internal fun accountConfig(): QQMusicAccountConfig = QQMusicAccountConfig(
        uin = string(KEY_ACCOUNT_UIN, DEFAULT_ACCOUNT_CONFIG.uin),
        uid = string(KEY_ACCOUNT_UID, DEFAULT_ACCOUNT_CONFIG.uid),
        guid = string(KEY_ACCOUNT_GUID, DEFAULT_ACCOUNT_CONFIG.guid),
        openUdid = string(KEY_ACCOUNT_OPEN_UDID, DEFAULT_ACCOUNT_CONFIG.openUdid)
    ).normalized()

    fun triggers(): List<String> {
        val value = string(KEY_TRIGGERS, DEFAULT_TRIGGERS)
        return value.split(',', '，', '\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .ifEmpty { listOf(DEFAULT_TRIGGERS) }
    }

    fun allowedTalkers(): Set<String> = parseStringSet(string(KEY_ALLOWED_TALKERS, ""))

    fun saveAllowedTalkers(values: Set<String>) {
        prefs?.edit()?.putString(KEY_ALLOWED_TALKERS, encodeStringSet(values))?.commit()
    }

    private fun boolean(key: String, defaultValue: Boolean): Boolean = runCatching {
        prefs?.getBoolean(key, defaultValue) ?: defaultValue
    }.getOrDefault(defaultValue)

    private fun int(key: String, defaultValue: Int): Int = runCatching {
        prefs?.getInt(key, defaultValue) ?: defaultValue
    }.getOrDefault(defaultValue)

    private fun string(key: String, defaultValue: String): String = runCatching {
        prefs?.getString(key, defaultValue) ?: defaultValue
    }.getOrDefault(defaultValue)

    companion object {
        const val PREFS_NAME = "Yoo_qq_music_order_config"

        const val KEY_ENABLE = "qq_music_order_enable"
        const val KEY_INTERCEPT_OWN_COMMAND = "qq_music_order_intercept_own_command"
        const val KEY_SEND_AS_CARD = "qq_music_order_send_as_card"
        const val KEY_SEND_AS_VOICE = "qq_music_order_send_as_voice"
        const val KEY_USE_MUSIC_VIDEO_CARD = "qq_music_order_use_music_video_card"
        const val KEY_LIST_SELECTION_MODE = "qq_music_order_list_selection_mode"
        const val KEY_XML_LIST_MODE = "qq_music_order_xml_list_mode"
        const val KEY_SEARCH_LIST_LENGTH = "qq_music_order_search_list_length"
        const val KEY_CUSTOM_SINGER = "qq_music_order_custom_singer"
        const val KEY_DEFAULT_SINGER = "qq_music_order_default_singer"
        const val KEY_APP_ID = "qq_music_order_app_id"
        const val KEY_ACCOUNT_UIN = "qq_music_order_account_uin"
        const val KEY_ACCOUNT_UID = "qq_music_order_account_uid"
        const val KEY_ACCOUNT_GUID = "qq_music_order_account_guid"
        const val KEY_ACCOUNT_OPEN_UDID = "qq_music_order_account_open_udid"
        const val KEY_TRIGGERS = "qq_music_order_triggers"
        const val KEY_REPLACE_COVER_WITH_AVATAR = "qq_music_order_replace_cover_with_avatar"
        const val KEY_REPLACE_SINGER_WITH_NICKNAME = "qq_music_order_replace_singer_with_nickname"
        const val KEY_ALLOWED_TALKERS = "qq_music_order_allowed_talkers"

        const val DEFAULT_ENABLE = false
        const val DEFAULT_INTERCEPT_OWN_COMMAND = false
        const val DEFAULT_SEND_AS_CARD = true
        const val DEFAULT_SEND_AS_VOICE = false
        const val DEFAULT_USE_MUSIC_VIDEO_CARD = false
        const val DEFAULT_LIST_SELECTION_MODE = true
        const val DEFAULT_XML_LIST_MODE = false
        const val DEFAULT_SEARCH_LIST_LENGTH = 10
        const val MIN_SEARCH_LIST_LENGTH = 1
        const val MAX_SEARCH_LIST_LENGTH = 20
        const val DEFAULT_CUSTOM_SINGER = false
        const val DEFAULT_SINGER = ""
        const val DEFAULT_APP_ID = "wx485a97c844086dc9"
        internal val DEFAULT_ACCOUNT_CONFIG = QQMusicAccountConfig.DEFAULT
        const val DEFAULT_TRIGGERS = "点歌"
        const val DEFAULT_REPLACE_COVER_WITH_AVATAR = false
        const val DEFAULT_REPLACE_SINGER_WITH_NICKNAME = false

        @JvmStatic
        fun parseStringSet(value: String?): Set<String> {
            if (value.isNullOrBlank()) return emptySet()
            return runCatching {
                val array = JSONArray(value)
                buildSet {
                    for (index in 0 until array.length()) {
                        array.optString(index).trim().takeIf { it.isNotEmpty() }?.let(::add)
                    }
                }
            }.getOrDefault(emptySet())
        }

        @JvmStatic
        fun encodeStringSet(values: Set<String>): String {
            return JSONArray().apply {
                values.map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .distinct()
                    .forEach(::put)
            }.toString()
        }
    }
}
