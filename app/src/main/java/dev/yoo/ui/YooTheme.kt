package dev.yoo.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import dev.yoo.ui.miuix.isDarkMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme

/** Single neutral palette shared by glass controls and retained native-style dialogs. */
@Composable
internal fun YooTheme(context: Context, content: @Composable () -> Unit) {
    val dark = isDarkMode(context)
    val accent = if (dark) SettingsPalette.DarkAccent else SettingsPalette.LightAccent
    val background = if (dark) Color(0xFF17191B) else Color(0xFFF7F8FA)
    val surface = if (dark) Color(0xFF24272A) else Color.White
    val colors = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = if (dark) SettingsPalette.DarkAccent else Color(0xFF555B61),
        primaryVariant = accent.copy(alpha = if (dark) 0.24f else 0.12f),
        onPrimary = if (dark) Color(0xFF202327) else Color.White,
        onPrimaryVariant = if (dark) Color(0xFFE3E5E8) else Color(0xFF42474C),
        primaryContainer = accent.copy(alpha = if (dark) 0.20f else 0.10f),
        onPrimaryContainer = if (dark) Color(0xFFE3E5E8) else Color(0xFF42474C),
        onSurfaceVariantSummary = accent,
        background = background,
        surface = surface,
        surfaceVariant = if (dark) Color(0xFF2C3033) else Color(0xFFF0F2F3),
        secondaryVariant = if (dark) Color(0xFF303438) else Color(0xFFF0F2F3),
        surfaceContainer = surface,
        surfaceContainerHigh = if (dark) Color(0xFF2C3033) else Color(0xFFF1F3F4),
        surfaceContainerHighest = if (dark) Color(0xFF34383C) else Color(0xFFE9EDEE),
        dividerLine = if (dark) Color(0xFF383D40) else Color(0xFFE7EBED)
    )
    MiuixTheme(colors = colors, content = content)
}
