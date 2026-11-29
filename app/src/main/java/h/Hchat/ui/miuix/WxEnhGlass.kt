package h.Hchat.ui.miuix

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.wxenh.ui.SettingsActionButton
import dev.wxenh.ui.SettingsSwitchRow
import dev.wxenh.ui.settingsSurface

/** Source-compatible entry points for retained feature pages; design lives in dev.wxenh.ui. */
@Composable
internal fun Modifier.wxEnhGlassSurface(radius: Dp = 20.dp, frosted: Boolean = false, accent: Boolean = false): Modifier =
    settingsSurface(accent = accent, radius = radius)

@Composable
internal fun WxEnhGlassSwitchRow(checked: Boolean, title: String, summary: String, enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit) = SettingsSwitchRow(checked, title, summary, enabled, onCheckedChange)

@Composable
internal fun WxEnhGlassActionButton(text: String, modifier: Modifier, filled: Boolean, onClick: () -> Unit) =
    SettingsActionButton(text, modifier, filled, onClick)
