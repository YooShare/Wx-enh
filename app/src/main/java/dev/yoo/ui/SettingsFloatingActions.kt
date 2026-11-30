package dev.yoo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yoo.ui.settingsClick
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Compact neutral action stack. The scaffold owns position, insets and scrolling clearance. */
@Composable
internal fun SettingsFloatingActions(actions: List<PageAction>) {
    val colors = MiuixTheme.colorScheme
    Column(
        modifier = Modifier.widthIn(min = 100.dp, max = 184.dp).width(IntrinsicSize.Max),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        actions.forEachIndexed { index, action ->
            key(index, action.text) {
                Box(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(if (action.emphasized) colors.primary else colors.surfaceContainerHighest)
                        .settingsClick(enabled = action.enabled, onClick = action.onClick),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = action.text,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
                        color = (if (action.emphasized) colors.onPrimary else colors.onSurface)
                            .copy(alpha = if (action.enabled) 1f else 0.42f),
                        fontSize = 14.sp,
                        fontWeight = if (action.emphasized) FontWeight.SemiBold else FontWeight.Medium,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}
