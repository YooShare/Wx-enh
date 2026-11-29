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

/** Only genuine master keys appear here; independent gesture/SNS sub-switches stay in details. */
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
    Row(Modifier.fillMaxWidth().heightIn(min = 84.dp).padding(end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).clickable(role = Role.Button, onClick = onOpen)
            .padding(start = 18.dp, end = 12.dp, top = 17.dp, bottom = 17.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(provider.title(), modifier = Modifier.weight(1f, fill = false), fontSize = 16.sp,
                    fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
                InteractionHint(if (spec == null) "配置" else "单击")
            }
            if (provider.subtitle().isNotBlank()) Text(provider.subtitle(), fontSize = 13.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
        if (spec != null && preferences != null) {
            Box(Modifier.size(56.dp, 48.dp).semantics(mergeDescendants = true) {
                stateDescription = provider.title() + if (checked) "，已开启" else "，已关闭"
            }.toggleable(checked, enabled = !busy, role = Role.Switch, onValueChange = { next ->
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
            }), contentAlignment = Alignment.Center) { SettingsToggleVisual(checked, !busy) }
        }
    }
}
