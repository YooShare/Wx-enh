package dev.yoo.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.*
import dev.yoo.product.FeatureCatalog
import dev.yoo.hooks.items.antirecall.AntiRecallSettings
import dev.yoo.hooks.items.callmedialimit.CallMediaLimitSettings
import dev.yoo.hooks.items.emojisave.EmojiSaveSettings
import dev.yoo.hooks.items.profileid.ProfileIdSettings
import dev.yoo.hooks.items.typingreport.TypingReportBlockSettings
import dev.yoo.hooks.items.fakescancamera.FakeScanCameraSettings
import dev.yoo.hooks.items.inputhint.InputHintSettings
import dev.yoo.hooks.items.moments.RemoveMomentsAdsSettings
import dev.yoo.hooks.items.musicorder.QQMusicOrderSettings
import dev.yoo.hooks.items.moments.SnsAntiRecallSettings
import dev.yoo.hooks.items.quickterminate.QuickTerminateSettings
import dev.yoo.hooks.items.swipequote.SwipeQuoteSettings
import dev.yoo.hooks.items.scheduledtask.ScheduledTaskSettings
import dev.yoo.hooks.items.script.ScriptPluginSettings
import dev.yoo.hooks.items.gameemoji.GameEmojiSettings
import dev.yoo.hooks.items.chattime.ChatTimeStyleSettings
import dev.yoo.hooks.items.statuslimit.StatusTextLimitSettings
import dev.yoo.hooks.items.yooextra.YooExtraSettings
import dev.yoo.preferences.YooStorage
import dev.yoo.ui.FeatureSettingsProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class TogglePreference(
    val file: String,
    val key: String,
    val default: Boolean,
    val observedKeys: Set<String> = setOf(key),
    val readValue: ((SharedPreferences) -> Boolean)? = null,
    val writeValue: ((SharedPreferences, Boolean) -> Unit)? = null
) {
    fun value(preferences: SharedPreferences): Boolean =
        readValue?.invoke(preferences) ?: preferences.getBoolean(key, default)
}

private val toggles = mapOf(
    FeatureCatalog.ANTI_RECALL to TogglePreference(AntiRecallSettings.PREFS_NAME, AntiRecallSettings.KEY_ENABLE, AntiRecallSettings.DEFAULT_ENABLE),
    FeatureCatalog.GESTURES to TogglePreference(
        SwipeQuoteSettings.PREFS_NAME,
        SwipeQuoteSettings.KEY_HOME_ENABLE,
        SwipeQuoteSettings.DEFAULT_HOME_ENABLE,
        observedKeys = setOf(
            SwipeQuoteSettings.KEY_HOME_ENABLE,
            SwipeQuoteSettings.KEY_ENABLE,
            SwipeQuoteSettings.KEY_REPEAT_ENABLE,
            SwipeQuoteSettings.KEY_REPEAT_MENU_ENABLE
        ),
        readValue = SwipeQuoteSettings::homeEnabled
    ),
    FeatureCatalog.SNS_ANTI_RECALL to TogglePreference(
        SnsAntiRecallSettings.PREFS_NAME,
        SnsAntiRecallSettings.KEY_HOME_ENABLE,
        SnsAntiRecallSettings.DEFAULT_HOME_ENABLE,
        observedKeys = setOf(
            SnsAntiRecallSettings.KEY_HOME_ENABLE,
            SnsAntiRecallSettings.KEY_ENABLE,
            SnsAntiRecallSettings.KEY_COMMENT_ENABLE
        ),
        readValue = SnsAntiRecallSettings::homeEnabled
    ),
    FeatureCatalog.MUSIC to TogglePreference(QQMusicOrderSettings.PREFS_NAME, QQMusicOrderSettings.KEY_ENABLE, QQMusicOrderSettings.DEFAULT_ENABLE),
    FeatureCatalog.SCHEDULE to TogglePreference(ScheduledTaskSettings.PREFS_NAME, ScheduledTaskSettings.KEY_ENABLE, ScheduledTaskSettings.DEFAULT_ENABLE),
    FeatureCatalog.TERMINATE to TogglePreference(QuickTerminateSettings.PREFS_NAME, QuickTerminateSettings.KEY_ENABLE, QuickTerminateSettings.DEFAULT_ENABLE),
    FeatureCatalog.LOCAL_PLUGINS to TogglePreference(ScriptPluginSettings.PREFS_NAME, ScriptPluginSettings.KEY_ENABLE, ScriptPluginSettings.DEFAULT_ENABLE),
    FeatureCatalog.MOMENTS_ADS to TogglePreference(RemoveMomentsAdsSettings.PREFS_NAME, RemoveMomentsAdsSettings.KEY_ENABLE, RemoveMomentsAdsSettings.DEFAULT_ENABLE),
    FeatureCatalog.INPUT_HINT to TogglePreference(InputHintSettings.PREFS_NAME, InputHintSettings.KEY_ENABLE, InputHintSettings.DEFAULT_ENABLE),
    FeatureCatalog.SCAN_CAMERA to TogglePreference(FakeScanCameraSettings.PREFS_NAME, FakeScanCameraSettings.KEY_ENABLE, FakeScanCameraSettings.DEFAULT_ENABLE),
    FeatureCatalog.TYPING_REPORT_BLOCK to TogglePreference(TypingReportBlockSettings.PREFS_NAME, TypingReportBlockSettings.KEY_ENABLE, TypingReportBlockSettings.DEFAULT_ENABLE),
    FeatureCatalog.EMOJI_SAVE to TogglePreference(EmojiSaveSettings.PREFS_NAME, EmojiSaveSettings.KEY_ENABLE, EmojiSaveSettings.DEFAULT_ENABLE),
    FeatureCatalog.CALL_MEDIA_LIMIT to TogglePreference(CallMediaLimitSettings.PREFS_NAME, CallMediaLimitSettings.KEY_ENABLE, CallMediaLimitSettings.DEFAULT_ENABLE),
    FeatureCatalog.PROFILE_ID to TogglePreference(ProfileIdSettings.PREFS_NAME, ProfileIdSettings.KEY_ENABLE, ProfileIdSettings.DEFAULT_ENABLE),
    FeatureCatalog.GAME_EMOJI to TogglePreference(
        GameEmojiSettings.PREFS_NAME,
        GameEmojiSettings.KEY_FIXED_RESULT,
        GameEmojiSettings.DEFAULT_FIXED_RESULT,
        observedKeys = setOf(GameEmojiSettings.KEY_FIXED_RESULT, GameEmojiSettings.KEY_PICK_BEFORE_SEND),
        readValue = { prefs ->
            prefs.getBoolean(GameEmojiSettings.KEY_FIXED_RESULT, GameEmojiSettings.DEFAULT_FIXED_RESULT) ||
                prefs.getBoolean(GameEmojiSettings.KEY_PICK_BEFORE_SEND, GameEmojiSettings.DEFAULT_PICK_BEFORE_SEND)
        },
        writeValue = { prefs, enabled ->
            val editor = prefs.edit()
            if (!enabled) {
                editor.putBoolean(GameEmojiSettings.KEY_FIXED_RESULT, false)
                    .putBoolean(GameEmojiSettings.KEY_PICK_BEFORE_SEND, false)
            } else if (!prefs.getBoolean(GameEmojiSettings.KEY_FIXED_RESULT, GameEmojiSettings.DEFAULT_FIXED_RESULT) &&
                !prefs.getBoolean(GameEmojiSettings.KEY_PICK_BEFORE_SEND, GameEmojiSettings.DEFAULT_PICK_BEFORE_SEND)) {
                editor.putBoolean(GameEmojiSettings.KEY_FIXED_RESULT, true)
            }
            editor.apply()
        }
    ),
    FeatureCatalog.MESSAGE_TIME to TogglePreference(YooExtraSettings.PREFS_NAME, YooExtraSettings.KEY_MESSAGE_DETAILS, YooExtraSettings.DEFAULT_MESSAGE_DETAILS),
    FeatureCatalog.CHAT_TIME_STYLE to TogglePreference(ChatTimeStyleSettings.PREFS_NAME, ChatTimeStyleSettings.KEY_ENABLE, ChatTimeStyleSettings.DEFAULT_ENABLE),
    FeatureCatalog.STATUS_TEXT_LIMIT to TogglePreference(StatusTextLimitSettings.PREFS_NAME, StatusTextLimitSettings.KEY_ENABLE, StatusTextLimitSettings.DEFAULT_ENABLE)
)

/** Home switches reuse legacy masters or preserve existing children behind new feature gates. */
@Composable
internal fun FeatureControlRow(context: Context, provider: FeatureSettingsProvider, onOpen: () -> Unit) {
    val featureId = provider.featureId()
    val appContext = context.applicationContext ?: context
    val scope = rememberCoroutineScope()
    var busy by remember(featureId) { mutableStateOf(false) }
    val spec = toggles[featureId]
    val preferences = remember(context, spec) { spec?.let { YooStorage.preferences(context, it.file) } }
    var checked by remember(preferences, spec) {
        mutableStateOf(spec != null && preferences?.let(spec::value) == true)
    }
    DisposableEffect(preferences, spec) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
            if (spec != null && (key == null || key in spec.observedKeys)) checked = spec.value(prefs)
        }
        preferences?.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences?.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val onToggle: (Boolean) -> Unit = { next ->
        if (spec != null && preferences != null && !busy) {
            if (featureId == FeatureCatalog.LOCAL_PLUGINS) {
                busy = true
                scope.launch {
                    try {
                        val result = withContext(Dispatchers.IO) {
                            runCatching {
                                dev.yoo.hooks.items.script.ScriptPluginRuntime.setGlobalEnabled(appContext, next).getOrThrow()
                            }
                        }
                        checked = spec.value(preferences)
                        result.exceptionOrNull()?.let { error ->
                            android.widget.Toast.makeText(appContext, "切换失败: ${error.message}", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    } finally { busy = false }
                }
            } else {
                checked = next
                spec.writeValue?.invoke(preferences, next)
                    ?: preferences.edit().putBoolean(spec.key, next).apply()
                if (featureId == FeatureCatalog.SCHEDULE) {
                    dev.yoo.hooks.items.scheduledtask.ScheduledTaskRuntimeCoordinator.reload()
                }
            }
        }
    }
    val hasDetails = FeatureUiPolicy.hasDetails(featureId)
    HomeFeatureRow(
        checked = checked,
        title = provider.title(),
        summary = provider.subtitle(),
        enabled = !busy,
        detailHint = FeatureUiPolicy.detailHint(featureId),
        onOpen = if (hasDetails) onOpen else null,
        onCheckedChange = onToggle
    )
}
