package dev.wxenh.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Product-owned tokens. Compatibility preferences and third-party notices live separately. */
internal object SettingsPalette {
    val LightBackground = Color(0xFFF7F8FA)
    val DarkBackground = Color(0xFF17191B)
    val LightSurface = Color.White
    val DarkSurface = Color(0xFF24272A)
    val LightAccent = Color(0xFF19AFCB)
    val DarkAccent = Color(0xFF70CDDF)
}

/** Flat surfaces avoid offscreen backdrop recordings and per-row runtime shaders. */
@Composable
internal fun Modifier.settingsSurface(accent: Boolean = false, radius: androidx.compose.ui.unit.Dp = 20.dp): Modifier {
    val dark = isSystemInDarkTheme()
    val base = if (dark) SettingsPalette.DarkSurface else SettingsPalette.LightSurface
    val tint = if (dark) SettingsPalette.DarkAccent else SettingsPalette.LightAccent
    return clip(RoundedCornerShape(radius.coerceAtMost(20.dp))).background(if (accent) lerp(base, tint, 0.12f) else base)
}

@Composable
internal fun InteractionHint(label: String = "单击") {
    Text(
        text = label,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        fontSize = 11.sp,
        modifier = Modifier.padding(start = 8.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MiuixTheme.colorScheme.secondaryVariant)
            .padding(horizontal = 8.dp, vertical = 3.dp).clearAndSetSemantics {}
    )
}

/** Animation only invalidates the tiny canvas, rather than recomposing the page. */
@Composable
internal fun SettingsToggleVisual(checked: Boolean, enabled: Boolean = true) {
    val dark = isSystemInDarkTheme()
    val progress = animateFloatAsState(if (checked) 1f else 0f, tween(160), label = "settingsToggle")
    val off = if (dark) Color(0xFF44484C) else Color(0xFFE4E6E8)
    val on = if (dark) SettingsPalette.DarkAccent else SettingsPalette.LightAccent
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    Canvas(Modifier.size(46.dp, 28.dp).clearAndSetSemantics {}) {
        val p = progress.value
        val alpha = if (enabled) 1f else 0.42f
        val radius = size.height / 2f
        drawRoundRect(lerp(off, on, p).copy(alpha = alpha), cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius))
        val knob = radius - 3.dp.toPx()
        drawCircle(Color.White.copy(alpha = alpha), knob,
            center = androidx.compose.ui.geometry.Offset(radius + (size.width - size.height) * if (rtl) (1f - p) else p, radius))
    }
}

@Composable
internal fun SettingsSwitchRow(
    checked: Boolean, title: String, summary: String, enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 68.dp)
            .semantics(mergeDescendants = true) { stateDescription = if (checked) "已开启" else "已关闭" }
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = 18.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.46f))
            if (summary.isNotBlank()) Text(summary, fontSize = 13.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = if (enabled) 1f else 0.46f))
        }
        SettingsToggleVisual(checked, enabled)
    }
}

@Composable
internal fun SettingsActionButton(text: String, modifier: Modifier, filled: Boolean, onClick: () -> Unit) {
    Text(text, modifier = modifier.settingsSurface(accent = filled)
        .clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp)
        .padding(horizontal = 12.dp, vertical = 14.dp),
        color = if (filled) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
        fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
}
