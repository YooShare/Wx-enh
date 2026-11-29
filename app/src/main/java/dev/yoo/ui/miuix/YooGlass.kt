package dev.yoo.ui.miuix

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.yoo.ui.SettingsActionButton
import dev.yoo.ui.SettingsSwitchRow
import dev.yoo.ui.settingsSurface

/** Source-compatible entry points for retained feature pages; design lives in dev.yoo.ui. */
@Composable
internal fun Modifier.yooGlassSurface(radius: Dp = 20.dp, frosted: Boolean = false, accent: Boolean = false): Modifier =
    settingsSurface(accent = accent, radius = radius)

@Composable
internal fun YooGlassSwitchRow(checked: Boolean, title: String, summary: String, enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit) = SettingsSwitchRow(checked, title, summary, enabled, onCheckedChange)

@Composable
internal fun YooGlassActionButton(text: String, modifier: Modifier, filled: Boolean, onClick: () -> Unit) =
    SettingsActionButton(text, modifier, filled, onClick)
