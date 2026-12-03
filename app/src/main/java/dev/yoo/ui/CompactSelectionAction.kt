package dev.yoo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yoo.ui.settingsClick
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Small visual chip with its own full-size, non-overlapping accessible hit target. */
@Composable
internal fun CompactSelectionAction(
    text: String,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    visualMinHeight: Dp = 28.dp,
    onClick: () -> Unit
) {
    val colors = MiuixTheme.colorScheme
    Box(
        modifier = modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .settingsClick(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier.heightIn(min = visualMinHeight).clip(RoundedCornerShape(14.dp))
                .background(colors.secondaryVariant)
                .padding(horizontal = 8.dp, vertical = 3.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                color = colors.primary.copy(alpha = if (enabled) 1f else 0.42f),
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}
