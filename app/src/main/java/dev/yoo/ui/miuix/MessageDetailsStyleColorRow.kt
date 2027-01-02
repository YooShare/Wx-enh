package dev.yoo.ui.miuix

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yoo.ui.FeatureSummaryText
import dev.yoo.ui.InteractionHint
import dev.yoo.ui.SettingsRowTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Branch-layout API for the message page, backed by the existing solid-color editor. */
@Composable
internal fun ColorPickerRow(
    title: String,
    summary: String,
    value: String,
    allowGradient: Boolean,
    onReset: () -> Unit,
    onValueChange: (String) -> Unit
) {
    MessageDetailsStyleColorRow(title, summary, value, onReset, onValueChange)
}

/** Message-time-only solid-color editor; other color rows keep their existing styling. */
@Composable
internal fun MessageDetailsStyleColorRow(
    title: String,
    summary: String,
    value: String,
    onReset: () -> Unit,
    onValueChange: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SettingsRowTitle(title, modifier = Modifier.weight(1f, fill = false))
                    InteractionHint()
                }
                FeatureSummaryText("$summary，支持 #RRGGBB / #AARRGGBB")
            }
            ColorPreviewDot(cleanUiColor(value))
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicTextField(
                value = value,
                onValueChange = { onValueChange(it.take(9)) },
                textStyle = TextStyle(
                    color = MiuixTheme.colorScheme.onSurface,
                    fontSize = 14.sp
                ),
                modifier = Modifier.weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MiuixTheme.colorScheme.secondaryVariant)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            )
            Text(
                text = "重置",
                color = MiuixTheme.colorScheme.primary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onReset)
                    .background(MiuixTheme.colorScheme.secondaryVariant)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            )
        }
        if (expanded) {
            PsColorPicker(
                value = cleanUiColor(value),
                onValueChange = onValueChange,
                modifier = Modifier.padding(top = 8.dp)
            )
            Column(modifier = Modifier.padding(top = 8.dp)) {
                FeatureSummaryText("可直接输入颜色值，也可以用色盘取色；清空输入框可恢复默认色")
            }
        }
    }
}
