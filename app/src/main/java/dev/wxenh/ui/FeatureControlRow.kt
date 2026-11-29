package dev.wxenh.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.wxenh.product.FeatureCatalog
import h.Hchat.hooks.items.antirecall.AntiRecallSettings
import h.Hchat.hooks.items.fakescancamera.FakeScanCameraSettings
import h.Hchat.hooks.items.inputhint.InputHintSettings
import h.Hchat.hooks.items.moments.RemoveMomentsAdsSettings
import h.Hchat.hooks.items.musicorder.QQMusicOrderSettings
import h.Hchat.hooks.items.quickterminate.QuickTerminateSettings
import h.Hchat.hooks.items.scheduledtask.ScheduledTaskSettings
import h.Hchat.hooks.items.script.ScriptPluginSettings
import h.Hchat.preferences.HchatStorage
import h.Hchat.ui.FeatureSettingsProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private data class TogglePreference(val file: String, val key: String, val default: Boolean)
private val toggles = mapOf(
    FeatureCatalog.ANTI_RECALL to TogglePreference(AntiRecallSettings.PREFS_NAME, AntiRecallSettings.KEY_ENABLE, AntiRecallSettings.DEFAULT_ENABLE),
    FeatureCatalog.MUSIC to TogglePreference(QQMusicOrderSettings.PREFS_NAME, QQMusicOrderSettings.KEY_ENABLE, QQMusicOrderSettings.DEFAULT_ENABLE),
    FeatureCatalog.SCHEDULE to TogglePreference(ScheduledTaskSettings.PREFS_NAME, ScheduledTaskSettings.KEY_ENABLE, ScheduledTaskSettings.DEFAULT_ENABLE),
    FeatureCatalog.TERMINATE to TogglePreference(QuickTerminateSettings.PREFS_NAME, QuickTerminateSettings.KEY_ENABLE, QuickTerminateSettings.DEFAULT_ENABLE),
    FeatureCatalog.LOCAL_PLUGINS to TogglePreference(ScriptPluginSettings.PREFS_NAME, ScriptPluginSettings.KEY_ENABLE, ScriptPluginSettings.DEFAULT_ENABLE),
    FeatureCatalog.MOMENTS_ADS to TogglePreference(RemoveMomentsAdsSettings.PREFS_NAME, RemoveMomentsAdsSettings.KEY_ENABLE, RemoveMomentsAdsSettings.DEFAULT_ENABLE),
    FeatureCatalog.INPUT_HINT to TogglePreference(InputHintSettings.PREFS_NAME, InputHintSettings.KEY_ENABLE, InputHintSettings.DEFAULT_ENABLE),
    FeatureCatalog.SCAN_CAMERA to TogglePreference(FakeScanCameraSettings.PREFS_NAME, FakeScanCameraSettings.KEY_ENABLE, FakeScanCameraSettings.DEFAULT_ENABLE)
)

/** Eight genuine master keys; only seven rows navigate, three rows act solely as switches. */
@Composable
internal fun FeatureControlRow(context: Context, provider: FeatureSettingsProvider, onOpen: () -> Unit) {
    val featureId = provider.featureId()
    val appContext = context.applicationContext ?: context
    val scope = rememberCoroutineScope()
    var busy by remember(featureId) { mutableStateOf(false) }
    val spec = toggles[featureId]
    val preferences = remember(context, spec) { spec?.let { HchatStorage.preferences(context, it.file) } }
    var checked by remember(preferences, spec) { mutableStateOf(spec != null && preferences?.getBoolean(spec.key, spec.default) == true) }
    DisposableEffect(preferences, spec) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
            if (key == null || key == spec?.key) checked = spec != null && prefs.getBoolean(spec.key, spec.default)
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
                                h.Hchat.hooks.items.script.ScriptPluginRuntime.setGlobalEnabled(appContext, next).getOrThrow()
                            }
                        }
                        checked = preferences.getBoolean(spec.key, spec.default)
                        result.exceptionOrNull()?.let { error ->
                            android.widget.Toast.makeText(appContext, "切换失败: ${error.message}", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    } finally { busy = false }
                }
            } else {
                checked = next
                preferences.edit().putBoolean(spec.key, next).apply()
                if (featureId == FeatureCatalog.SCHEDULE) {
                    h.Hchat.hooks.items.scheduledtask.ScheduledTaskRuntimeCoordinator.reload()
                }
            }
        }
    }
    if (!FeatureUiPolicy.hasDetails(featureId)) {
        // A single toggle target, with no inert entry label or secondary settings route.
        SettingsSwitchRow(checked, provider.title(), provider.subtitle(), !busy, onToggle)
    } else {
        Row(Modifier.fillMaxWidth().heightIn(min = 62.dp).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).settingsClick(onClick = onOpen)
                .padding(start = 18.dp, end = 12.dp, top = 11.dp, bottom = 11.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(provider.title(), modifier = Modifier.weight(1f, fill = false), fontSize = 15.sp,
                        fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
                    FeatureUiPolicy.detailHint(featureId)?.let { InteractionHint(it) }
                }
                if (provider.subtitle().isNotBlank()) Text(provider.subtitle(), fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
            if (spec != null && preferences != null) {
                SettingsSwitch(checked, provider.title(), enabled = !busy, onCheckedChange = onToggle)
            }
        }
    }
}
