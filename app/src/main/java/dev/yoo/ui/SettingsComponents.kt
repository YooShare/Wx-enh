package dev.yoo.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal object SettingsPalette {
    val LightBackground = Color(0xFFF7F8FA)
    val DarkBackground = Color(0xFF17191B)
    val LightSurface = Color.White
    val DarkSurface = Color(0xFF24272A)
    val LightAccent = Color(0xFF74797F)
    val DarkAccent = Color(0xFFBEC3C8)
}

/** Preserve focus/semantics without the default rectangular ripple/pressed overlay. */
@Composable
internal fun Modifier.settingsClick(enabled: Boolean = true, onClick: () -> Unit): Modifier =
    clickable(interactionSource = remember { MutableInteractionSource() }, indication = null,
        enabled = enabled, role = Role.Button, onClick = onClick)

@Composable
internal fun Modifier.settingsToggleable(checked: Boolean, enabled: Boolean = true,
    onValueChange: (Boolean) -> Unit): Modifier =
    toggleable(value = checked, interactionSource = remember { MutableInteractionSource() }, indication = null,
        enabled = enabled, role = Role.Switch, onValueChange = onValueChange)

@Composable
internal fun Modifier.settingsSurface(accent: Boolean = false, radius: androidx.compose.ui.unit.Dp = 20.dp): Modifier {
    val dark = isSystemInDarkTheme()
    val base = if (dark) SettingsPalette.DarkSurface else SettingsPalette.LightSurface
    val tint = if (dark) SettingsPalette.DarkAccent else SettingsPalette.LightAccent
    return clip(RoundedCornerShape(radius.coerceAtMost(20.dp))).background(if (accent) lerp(base, tint, 0.12f) else base)
}

@Composable
internal fun InteractionHint(label: String = "单击") {
    Text(label, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 10.sp,
        modifier = Modifier.padding(start = 8.dp).clip(RoundedCornerShape(10.dp))
            .background(MiuixTheme.colorScheme.secondaryVariant).padding(horizontal = 7.dp, vertical = 2.dp)
            .clearAndSetSemantics {})
}

/** The only animated feedback is inside the rounded switch track. */
@Composable
internal fun SettingsToggleVisual(checked: Boolean, enabled: Boolean = true) {
    val dark = isSystemInDarkTheme()
    val progress = animateFloatAsState(if (checked) 1f else 0f, tween(160), label = "settingsToggle")
    val off = if (dark) Color(0xFF44484C) else Color(0xFFE2E4E6)
    val on = if (dark) SettingsPalette.DarkAccent else SettingsPalette.LightAccent
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val thumb = if (dark && checked) Color(0xFF2B2E32) else Color.White
    Canvas(Modifier.size(44.dp, 26.dp).clearAndSetSemantics {}) {
        val p = progress.value
        val alpha = if (enabled) 1f else 0.42f
        val radius = size.height / 2f
        drawRoundRect(lerp(off, on, p).copy(alpha = alpha), cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius))
        drawCircle(thumb.copy(alpha = alpha), radius - 3.dp.toPx(),
            center = androidx.compose.ui.geometry.Offset(radius + (size.width - size.height) * (if (rtl) 1f - p else p), radius))
    }
}

/** A separate accessible target for rows that also open a detail page. */
@Composable
internal fun SettingsSwitch(checked: Boolean, title: String, enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit) {
    Box(Modifier.size(52.dp, 48.dp).semantics {
        contentDescription = title
        stateDescription = if (checked) "已开启" else "已关闭"
    }.settingsToggleable(checked, enabled, onCheckedChange), contentAlignment = Alignment.Center) {
        SettingsToggleVisual(checked, enabled)
    }
}

/** Shared title typography for setting rows. */
@Composable
internal fun SettingsRowTitle(text: String, enabled: Boolean = true, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, fontSize = 15.sp, fontWeight = FontWeight.Medium,
        color = MiuixTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.46f))
}

/** Shared typography/color token for setting-row descriptions. */
@Composable
internal fun FeatureSummaryText(text: String, enabled: Boolean = true) {
    if (text.isNotBlank()) {
        Text(text, fontSize = 12.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = if (enabled) 1f else 0.46f))
    }
}

@Composable
internal fun HomeFeatureRow(
    checked: Boolean,
    title: String,
    summary: String,
    enabled: Boolean,
    detailHint: String?,
    onOpen: (() -> Unit)?,
    onCheckedChange: (Boolean) -> Unit
) {
    val hasDetails = onOpen != null
    Row(
        Modifier.fillMaxWidth().heightIn(min = 62.dp)
            .then(if (hasDetails) Modifier else Modifier
                .semantics(mergeDescendants = true) {
                    stateDescription = if (checked) "已开启" else "已关闭"
                }
                .settingsToggleable(checked, enabled, onCheckedChange))
            .padding(end = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            Modifier.weight(1f)
                .then(if (onOpen != null) Modifier.settingsClick(enabled, onOpen) else Modifier)
                .padding(start = 18.dp, end = 12.dp, top = 11.dp, bottom = 11.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SettingsRowTitle(title, enabled, Modifier.weight(1f, fill = false))
                detailHint?.let { InteractionHint(it) }
            }
            FeatureSummaryText(summary, enabled)
        }
        if (hasDetails) {
            SettingsSwitch(checked, title, enabled, onCheckedChange)
        } else {
            Box(Modifier.size(52.dp, 48.dp).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
                SettingsToggleVisual(checked, enabled)
            }
        }
    }
}

@Composable
internal fun SettingsSwitchRow(checked: Boolean, title: String, summary: String, enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 58.dp)
        .semantics(mergeDescendants = true) { stateDescription = if (checked) "已开启" else "已关闭" }
        .settingsToggleable(checked, enabled, onCheckedChange).padding(horizontal = 18.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 14.dp)) {
            SettingsRowTitle(title, enabled)
            FeatureSummaryText(summary, enabled)
        }
        SettingsToggleVisual(checked, enabled)
    }
}

@Composable
internal fun SettingsActionButton(text: String, modifier: Modifier, filled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = modifier.settingsSurface(accent = filled).settingsClick(onClick = onClick)
            .heightIn(min = 48.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            color = if (filled) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center
        )
    }
}
